package com.github.irybov.account;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Validator;
import tools.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.Spy;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import com.github.irybov.shared.AccountDTO;
import com.github.irybov.shared.BillDTO;

//@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class AccountServiceTest {
	
	@Mock
	private TokenConfig tokenConfig;
//	@Mock
//	private Environment env;
//	@Mock
//	private Validator validator;
	@Mock
	private BillClient billClient;
//	private RestTemplate restTemplate;
	@Spy
	private AccountMapperImpl mapStruct;
	@Mock
	private AccountJDBC jdbc;
//	@Spy
//	private TransactionOperations txOps = TransactionOperations.withoutTransaction();
	@InjectMocks
	private AccountService service;
	@Mock
	private AccountService self;
	
	private Account account;
	
	@BeforeEach
	void prepare() {
		
		MockitoAnnotations.openMocks(this);
		service = new AccountService(tokenConfig, billClient, mapStruct, jdbc, self);
//		ReflectionTestUtils.setField(service, "self", self);
//		ReflectionTestUtils.setField(service, "secretFile", "src/test/resources/token_secret.txt");
		
		account = new Account();
		account.setId(0);
		account.setCreatedAt(Timestamp.valueOf(OffsetDateTime.now()
				.atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()));
		account.setName("Admin");
		account.setSurname("Adminov");
		account.setPhone("0000000000");
		account.setEmail("adminov@greenmail.io");
		account.setBirthday(LocalDate.of(2001, 01, 01));
		account.setPassword("superadmin");
		account.setRoles(Collections.singleton(Role.ADMIN.getName()));
		account.setActive(true);
	}
	
	@Test
	void can_create() {
		
		Registration registration = new Registration();
		registration.setName("Admin");
		registration.setSurname("Adminov");
		registration.setPhone("0000000000");
		registration.setEmail("adminov@greenmail.io");
		registration.setBirthday(LocalDate.of(2001, 01, 01));
		registration.setPassword("superadmin");
		
		when(self.update(any(Account.class))).thenReturn(account);
//		when(jdbc.save(account)).thenReturn(account);
		
		service.create(registration);
		assertThat(mapStruct.toDB(registration)).isExactlyInstanceOf(Account.class);
		
//		verify(jdbc).save(account);
		verify(self).update(any(Account.class));
	}
	
	@Test
	void can_update() {
		
		when(jdbc.save(any(Account.class))).thenReturn(account);
		assertThat(service.update(account)).isExactlyInstanceOf(Account.class);;
		verify(jdbc).save(any(Account.class));
	}
	
	@Test
	void can_generate_token() {
		
//		when(env.getProperty("token.secret")).thenReturn("1jqjnzVw3RKoCFhldHn19GoODxI758LxTkNeBBeXxYw=");
		when(tokenConfig.getSecret()).thenReturn("1jqjnzVw3RKoCFhldHn19GoODxI758LxTkNeBBeXxYw=");
//		when(env.getProperty("token.lifetime")).thenReturn("300");
		when(tokenConfig.getTokenLifetimeSeconds()).thenReturn(300L);
//		when(jdbc.findByPhone(anyString())).thenReturn(account);
		when(self.getAccount(anyString())).thenReturn(account);
		
		assertThat(service.generateToken("0000000000:superadmin")).isExactlyInstanceOf(String.class);
		
//		verify(jdbc).findByPhone(anyString());
		verify(self).getAccount(anyString());
//		verify(env).getProperty("token.secret");
		verify(tokenConfig).getSecret();
//		verify(env).getProperty("token.lifetime");
		verify(tokenConfig).getTokenLifetimeSeconds();
	}
	
	@Test
	void try_wrong_password() {
		
		String header = "0000000000:superclown";
		
		when(self.getAccount(anyString())).thenReturn(account);
//		when(jdbc.findByPhone(anyString())).thenReturn(account);
		
		assertThrows(ResponseStatusException.class, () -> service.generateToken(header));
		assertThatThrownBy(() -> service.generateToken(header)).isInstanceOf(ResponseStatusException.class);
		assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(() -> service.generateToken(header));
		
//		verify(jdbc, times(3)).findByPhone(anyString());
		verify(self, times(3)).getAccount(anyString());
	}
	
	@Test
	void request_disabled() {
		
		account.setActive(false);
		when(self.getAccount(anyString())).thenReturn(account);
		
		assertThrows(ResponseStatusException.class, () -> service.generateToken("0000000000:superadmin"));
		
		verify(self).getAccount(anyString());
	}

	@Test
	void can_get_one() {
		
//		Optional<Account> optional = Optional.of(account);
/*		
		when(jdbc.findById(anyInt())).thenReturn(optional);
		assertThat(service.getOne(anyInt())).isExactlyInstanceOf(AccountDTO.class);
		verify(jdbc).findById(anyInt());
*/		
//		BillDTO bill = new BillDTO();
		final int size = new Random().nextInt(Byte.MAX_VALUE + 1);
		List<BillDTO> list = 
//				Collections.nCopies(size, bill).stream()
				Stream.generate(() -> new BillDTO()).limit(size)
				.collect(Collectors.toList());
		int i = 0;
		for(BillDTO bill : list) bill.setId(new Integer(++i));
		Set<BillDTO> bills = new HashSet<>(list);

		when(self.getAccount(anyString())).thenReturn(account);
//		when(jdbc.findByPhone(anyString())).thenReturn(account);
//		when(restTemplate.exchange("http://BILL/bills/" + account.getId() + "/list", 
//				HttpMethod.GET, null, new ParameterizedTypeReference<List<BillDTO>>(){}))
//			.thenReturn(new ResponseEntity<List<BillDTO>>(bills, HttpStatus.OK));
		when(self.getList(anyInt())).thenReturn(BillsResult.success(bills));
//		when(billClient.getList(anyInt())).thenReturn(bills);
		
		AccountDTO account = service.getOne(anyString());
		assertThat(account).isExactlyInstanceOf(AccountDTO.class);
		assertThat(account.getBills().size()).isEqualTo(size);

		verify(self).getAccount(anyString());
//		verify(jdbc).findByPhone(anyString());
//		verify(restTemplate).exchange("http://BILL/bills/" + account.getId() + "/list", 
//				HttpMethod.GET, null, new ParameterizedTypeReference<List<BillDTO>>(){});
		verify(self).getList(anyInt());
//		verify(billClient).getList(anyInt());
	}
	
	@Test
	void request_absent() {
		
		when(jdbc.findByPhone(anyString())).thenReturn(null);
		
		assertThrows(ResponseStatusException.class, () -> service.getAccount(anyString()));
		assertThatThrownBy(() -> service.getAccount(anyString())).isInstanceOf(ResponseStatusException.class);
		assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(() -> service.getAccount(anyString()));
		
		when(jdbc.findById(anyInt())).thenReturn(null);
		
		assertThrows(ResponseStatusException.class, () -> service.getAccount(anyString()));
		assertThatThrownBy(() -> service.getAccount(anyString())).isInstanceOf(ResponseStatusException.class);
		assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(() -> service.getAccount(anyString()));
		
		verify(jdbc, times(6)).findByPhone(anyString());
	}
/*
	@Test
	void can_get_all() {
		
		final int size = new Random().nextInt(Byte.MAX_VALUE + 1);
		List<Account> accounts = Collections.nCopies(size, account).stream()
				.collect(Collectors.toList());
		
		when(jdbc.findAll()).thenReturn(accounts);
		
		List<AccountDTO> results = service.getAll();
		assertAll(
				() -> assertThat(results).hasSameClassAs(new ArrayList<AccountDTO>()),
				() -> assertThat(results.size()).isEqualTo(accounts.size()));
		
		verify(jdbc).findAll();
	}
*/
	@Test
	void can_find_accounts_slice() {
		
	    Pageable pageable = PageRequest.of(0, 10, Sort.by(Account::getId).descending());
	    Slice<Account> slice = new SliceImpl<>(List.of(account), pageable, true);

	    when(jdbc.findBySurnameStartingWithIgnoreCaseAndIsActive(anyString(), anyBoolean(), any())).thenReturn(slice);

	    Slice<AccountDTO> result = service.getAll("Admin", true, pageable);

	    assertAll(
	            () -> assertThat(result.getNumberOfElements()).isEqualTo(1),
	            () -> assertThat(result.getContent().get(0).getSurname()).isEqualTo("Adminov"),
	            () -> assertThat(result.hasNext()).isTrue()
	    );

	    verify(jdbc).findBySurnameStartingWithIgnoreCaseAndIsActive(anyString(), anyBoolean(), any());
	}
	
	@Test
	void can_change_password() {

		when(self.getAccount(anyString())).thenReturn(account);
		when(self.update(any(Account.class))).thenAnswer(inv -> inv.getArgument(0));
		
		service.changePassword(anyString(), "terminator");
//		assertThat(account.getPassword()).isEqualTo("terminator");
		
		verify(self).getAccount(anyString());
		verify(self).update(argThat(updated -> updated != account && "terminator".equals(updated.getPassword())));
	}
	
	@Test
	void can_add_bill() {

		when(jdbc.findById(anyInt())).thenReturn(Optional.of(account));
		when(self.update(any(Account.class))).thenReturn(account);
		
		service.onBillCreated(anyInt(), 1);
		assertThat(account.getBills().size()).isEqualTo(1);
		
		verify(jdbc).findById(anyInt());
		verify(self).update(any(Account.class));
	}
	
	@Test
	void can_delete_bill() {
		
		Set<Integer> bills = IntStream.range(1,5).collect(HashSet::new, Set::add, Set::addAll);
		account.setBills(bills);

		when(jdbc.findById(anyInt())).thenReturn(Optional.of(account));
		when(self.update(any(Account.class))).thenReturn(account);
		
		service.onBillDeleted(anyInt(), 1);
		assertThat(account.getBills().size()).isEqualTo(3);

		verify(jdbc).findById(anyInt());
		verify(self).update(any(Account.class));
	}
	
	@AfterEach
	void clear() {service = null; account = null;}
}
