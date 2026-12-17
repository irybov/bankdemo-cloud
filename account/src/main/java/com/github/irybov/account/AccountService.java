package com.github.irybov.account;

import java.time.Instant;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.crypto.SecretKey;

import org.springframework.beans.BeanUtils;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.ExampleMatcher;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.repository.query.FluentQuery.FetchableFluentQuery;
import org.springframework.data.util.Streamable;
import org.springframework.http.HttpStatus;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.github.irybov.shared.AccountDTO;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AccountService {
	
//    private final CursorCodec cursorCodec;
	private final TokenConfig tokenConfig;
//	private final Environment env;
//	@Value("${TOKEN_SECRET_FILE:/run/secrets/token_secret}")
//	private String secretFile;
//	private long tokenLifetimeSeconds;
    private final BillClient billClient;
	private final AccountMapper mapStruct;
	private final AccountJDBC jdbc;
	@Lazy
	private final AccountService self;
	
	private static final String ACCOUNTS = "accounts";
	private static final String KITS = "kits";
/*	
	@PostConstruct
	void init() {
		try {
			this.secret = Files.readString(Path.of(secretFile)).stripTrailing();
		}
		catch (IOException e) {
			throw new IllegalStateException("Failed to read token secret from " + secretFile, e);
		}
		if (this.secret.isBlank()) {
			throw new IllegalStateException("Token secret file is empty: " + secretFile);
		}
		
		String tokenLifetime = env.getRequiredProperty("token.lifetime");
		this.tokenLifetimeSeconds = Long.parseLong(tokenLifetime);
		if (this.tokenLifetimeSeconds <= 0) {
			throw new IllegalStateException("token.lifetime must be positive, got: " + this.tokenLifetimeSeconds);
		}
	}
*/	
	@Transactional
	public void create(Registration registration) {
			Account account = mapStruct.toDB(registration);
			self.update(account);
	};
	
	@Transactional(readOnly = true, noRollbackFor = Exception.class)
	public String generateToken(String header) {
		String[] login = header.split(":");
		Account account = self.getAccount(login[0]);
		if(account.getPassword().equals(login[1])) {
			if(!account.isActive()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account has been disabled");
//			SecretKey key = new SecretKeySpec(env.getProperty("token.secret").getBytes(), 
//			SecretKey key = new SecretKeySpec(secret.getBytes(), SignatureAlgorithm.HS256.getJcaName());
			SecretKey key = Keys.hmacShaKeyFor(tokenConfig.getSecret().getBytes());
			Instant now = Instant.now();
			String token = Jwts.builder()
					.claim("scope", account.getRoles())
					.claim("active", account.isActive())
					.subject(account.getPhone())
					.issuer("bankdemo")
//					.expiration(Date.from(now.plusSeconds(this.tokenLifetimeSeconds)))
					.expiration(Date.from(now.plusSeconds(tokenConfig.getTokenLifetimeSeconds())))
					.issuedAt(Date.from(now))
					.signWith(key, Jwts.SIG.HS256)
					.compact();
			return token;
		}
		throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Wrong password provided");
	};
	
//	@Transactional(readOnly = true, noRollbackFor = Exception.class)
	public AccountDTO getOne(String phone) {
		
		Account account = self.getAccount(phone);
		BillsResult billsResult = self.getList(account.getId());
		
		AccountDTO dto = mapStruct.toDTO(account);
	    dto.setBills(billsResult.bills());
	    dto.setBillsUnavailable(billsResult.unavailable());
		return dto;
	}

    @Cacheable(cacheNames = KITS, key = "#owner", unless = "#result.unavailable")
    public BillsResult getList(int owner) {return self.fetchList(owner);}
    @CircuitBreaker(name = "bill", fallbackMethod = "emptyList")
    public BillsResult fetchList(int owner) {return BillsResult.success(billClient.getList(owner));}
    private BillsResult emptyList(int owner, Throwable exception) {return BillsResult.fallback();}
//        if (exception instanceof ResponseStatusException ex && ex.getStatusCode().is4xxClientError()) throw ex;
    @Transactional(propagation = Propagation.MANDATORY)
    @CacheEvict(cacheNames = KITS, key = "#owner")
    public void refreshList(int owner) {}
	
	@Transactional(readOnly = true, noRollbackFor = Exception.class)
//	public List<AccountDTO> getAll() {return mapStruct.toList(jdbc.findAll());}
	public Slice<AccountDTO> getAll(String surname, Boolean isActive, Pageable pageable) {
	    Slice<Account> slice = (isActive == null)
	            ? jdbc.findBySurnameStartingWithIgnoreCase(surname, pageable)
	            : jdbc.findBySurnameStartingWithIgnoreCaseAndIsActive(surname, isActive, pageable);

	    return slice.map(mapStruct::toDTO);
	}
	
	@Transactional
	public void changePassword(String phone, String password) {
		Account updated = new Account();
		BeanUtils.copyProperties(self.getAccount(phone), updated);
		updated.setPassword(password);
		self.update(updated);
	}
	
	@Transactional(propagation = Propagation.REQUIRED, noRollbackFor = Exception.class)
	@Cacheable(cacheNames = ACCOUNTS, key = "#phone", sync = true)
	public Account getAccount(String phone) {
		Account account = jdbc.findByPhone(phone);
		if(account != null) return account;
		throw new ResponseStatusException(HttpStatus.NOT_FOUND, 
				String.format("Account with phone %s not found ", phone));
	}
	
	@Transactional(propagation = Propagation.MANDATORY)
	@CachePut(cacheNames = ACCOUNTS, key = "#result.phone", unless = "#result == null")
	public Account update(Account account) {
		return jdbc.save(account);
	}

	@Retryable(
		    includes = OptimisticLockingFailureException.class,
		    maxRetries = 2, // 1 initial attempt + 2 retries = 3 total attempts
		    delay = 50,
		    jitter = 10,
		    multiplier = 2
		)
	@Transactional
	public void onBillCreated(int owner, int billId) {
	    Account account = jdbc.findById(owner)
	            .orElseThrow(() -> new ResponseStatusException(
	                    HttpStatus.NOT_FOUND, String.format("Account with id %d not found", owner)));

	    Set<Integer> bills = (account.getBills() != null) ? new HashSet<>(account.getBills()) : new HashSet<>();
	    if (bills.add(billId)) {
	        account.setBills(bills);
	        self.refreshList(owner);
	        self.update(account);
	    }
	}
	
	@Retryable(
		    includes = OptimisticLockingFailureException.class,
		    maxRetries = 2, // 1 initial attempt + 2 retries = 3 total attempts
		    delay = 50,
		    jitter = 10,
		    multiplier = 2
		)
	@Transactional
	public void onBillDeleted(int owner, int billId) {
	    Account account = jdbc.findById(owner)
	            .orElseThrow(() -> new ResponseStatusException(
	                    HttpStatus.NOT_FOUND, String.format("Account with id %d not found", owner)));

	    if (account.getBills() != null && account.getBills().contains(billId)) {
	        Set<Integer> bills = new HashSet<>(account.getBills());
	        bills.remove(billId);
	        account.setBills(bills);
	        self.refreshList(owner);
	        self.update(account);
	    }
	}
	
}
