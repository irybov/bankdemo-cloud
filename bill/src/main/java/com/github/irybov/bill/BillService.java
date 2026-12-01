package com.github.irybov.bill;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
// import org.springframework.cloud.stream.annotation.EnableBinding;
import org.springframework.cloud.stream.function.StreamBridge;
// import org.springframework.cloud.stream.messaging.Source;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import com.github.irybov.shared.AccountRequest;
import com.github.irybov.shared.AccountServiceGrpc;
import com.github.irybov.shared.BillDTO;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;

// @EnableBinding(Source.class)
@Service
@Transactional
@RequiredArgsConstructor
//@CacheConfig(cacheNames = "bills")
public class BillService {
	
	private final BillMapper mapStruct;
	private final BillJDBC jdbc;
	private final JdbcTemplate template;
	// private final Source source;
	private final StreamBridge streamBridge;
	
//	private final ObjectProvider<BillService> self;
	@Lazy
	private final BillService self;
	private final AccountServiceGrpc.AccountServiceBlockingStub accountClient;
	
	private static final String BILLS = "bills";
	private static final String DTOS = "dtos";
	private static final String SETS = "sets";
	
	@Transactional(propagation = Propagation.NEVER)
	public BillDTO create(String currency, String phone) {
	    // 1. Network gRPC call happens OUTSIDE any DB transaction
	    int owner = fetchAccountIdByPhone(phone);
	    // 2. DB save + cache updates happen inside a short, atomic transaction
	    return self.saveNewBill(currency, owner);
	}
	@Transactional
	@CachePut(cacheNames = DTOS, key = "#result.id")
	public BillDTO saveNewBill(String currency, int owner) {
		
	    Bill bill = new Bill(currency, owner);
	    bill.create();
	    bill = jdbc.save(bill);

	    BillDTO dto = mapStruct.toDTO(bill);

	    // Note: Evicting SETS (or updating a fresh copy) stays safe with TransactionAwareCacheManagerProxy
	    Set<BillDTO> list = new HashSet<>(self.getList(owner));
	    list.add(dto);
	    self.updateCachedList(owner, list);

	    return dto;
	}
	private int fetchAccountIdByPhone(String phone) {
	    try {
	        AccountRequest request = AccountRequest.newBuilder()
	                .setPhone(phone)
	                .build();
	        return accountClient.getAccountInfo(request).getId();
	    } catch (StatusRuntimeException ex) {
	        if (ex.getStatus().getCode() == Status.Code.NOT_FOUND) {
	            throw new ResponseStatusException(
	                HttpStatus.NOT_FOUND,
	                ex.getStatus().getDescription()
	            );
	        }
	        throw new ResponseStatusException(
	            HttpStatus.BAD_GATEWAY,
	            "Account service error: " + ex.getStatus().getCode(),
	            ex
	        );
	    }
	}
	
	@Transactional(readOnly = true, noRollbackFor = Exception.class)
//	@Transactional(readOnly = true)
//	@Cacheable(cacheNames = DTOS, key = "#id", sync = true)
	@Cacheable(cacheNames = DTOS, key = "#id")
	public BillDTO getOne(int id) {return mapStruct.toDTO(self.getBill(id));}
	
	@Transactional(readOnly = true, noRollbackFor = Exception.class)
	@Cacheable(cacheNames = SETS, key = "#owner", sync = true)
//	public List<BillDTO> getList(int owner) {return mapStruct.toList(jdbc.findByOwner(owner));}
	public Set<BillDTO> getList(int owner) {return mapStruct.toSet(jdbc.findByOwner(owner));}
	
	public boolean changeStatus(int id) {
		
	    Timestamp now = Timestamp.from(Instant.now());
	    int updated = template.update(
	        "UPDATE bankdemo.bills SET is_active = NOT is_active, updated_at = ? WHERE id = ?", now, id
//	        "UPDATE bankdemo.bills SET is_active = NOT is_active WHERE id = ?", id
	    );
	    if (updated == 0) {
	        throw new EmptyResultDataAccessException("Bill not found with id: " + id, 1);
	    }
	    boolean isActive = Boolean.TRUE.equals(
	        template.queryForObject("SELECT is_active FROM bankdemo.bills WHERE id = ?", Boolean.class, id)
	    );
/*		
		String select = String.format("SELECT is_active FROM bankdemo.bills WHERE id = %d", id);
		boolean isActive = template.queryForObject(select, Boolean.class);
		isActive = !isActive;
//		isActive ^= true;
		String update = 
				String.format("UPDATE bankdemo.bills SET is_active = %b WHERE id = %d", isActive, id);
		template.update(update);
*/	
	    Bill bill = self.getBill(id);
	    bill.setActive(isActive);
	    bill.setUpdatedAt(now); // keeps entity cache 100% synced up with DB!
	    self.updateCachedBill(bill);
	    
//	    BillDTO dto = mapStruct.toDTO(bill);
	    BillDTO dto = self.getOne(id);
	    dto.setActive(isActive);
	    int owner = bill.getOwner();
	    Set<BillDTO> dtos = self.getList(owner);
	    dtos.remove(dto);
	    dto = self.updateCachedDTO(dto);
	    dtos.add(dto);
	    self.updateCachedList(owner, dtos);
//	    self.deleteCachedList(bill.getOwner());		
		return isActive;
	}
	
	public void updateBalance(Map<Integer, Double> data) {
		
		Set<Bill> bills = jdbc.findByIdIn(data.keySet());
		Map<Integer, Set<BillDTO>> ownerLists = new HashMap<>();
		
		for(Bill bill : bills) {
			int id = bill.getId();
			bill.update(data.get(id));
			self.updateCachedBill(bill);
			
			BillDTO dto = self.getOne(id);
			dto.setBalance(bill.getBalance());
			dto = self.updateCachedDTO(dto);
			
			int owner = bill.getOwner();
			// Fetches from Hazelcast only on the 1st bill for this owner; reuses the local Set after
			Set<BillDTO> dtos = ownerLists.computeIfAbsent(owner, o -> self.getList(o));
			dtos.remove(dto);
			dtos.add(dto);
		}
	    // Flush each owner's updated set once
	    ownerLists.forEach((owner, dtos) -> self.updateCachedList(owner, dtos));
		jdbc.saveAll(bills);
/*		
		template.batchUpdate("UPDATE bankdemo.bills SET balance = ? WHERE id = ?",
	             new BatchPreparedStatementSetter() {
		    @Override
		    public void setValues(PreparedStatement ps, int i) throws SQLException {
		        ps.setBigDecimal(1, bills.get(i).getBalance());
		        ps.setLong(2, bills.get(i).getId());
		    }
		    @Override
		    public int getBatchSize() {return bills.size();}
		});
*/
	    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
	        @Override
	        public void afterCommit() {
	            Message<Map<Integer, Double>> message = MessageBuilder.withPayload(data).build();
	    		// source.output().send(message);
	            streamBridge.send("output-out-0", message);
	        }
	    });
	}
	
	@Caching(evict = {
			@CacheEvict(cacheNames = DTOS, key = "#id"), 
			@CacheEvict(cacheNames = BILLS, key = "#id")
			})
	public void delete(int id) {
		
		Bill bill = self.getBill(id);
		BillDTO dto = self.getOne(id);
		int owner = bill.getOwner();
		Set<BillDTO> list = self.getList(owner);
		list.remove(dto);
		if(list.isEmpty()) self.deleteCachedList(owner);
		else self.updateCachedList(owner, list);
		jdbc.deleteById(id);
	}

	@Transactional(propagation = Propagation.MANDATORY)
	@CachePut(cacheNames = DTOS, key = "#result.id", unless = "#result == null")
	public BillDTO updateCachedDTO(BillDTO dto) {return dto;}
/*
	@Transactional(propagation = Propagation.SUPPORTS)
	@Cacheable(cacheNames = LISTS, key = "#owner", unless = "#result.isEmpty()")
	public Set<BillDTO> getCachedList(int owner) {return new LinkedHashSet<>();}
*/
	@Transactional(propagation = Propagation.MANDATORY)
	@CachePut(cacheNames = SETS, key = "#owner", unless = "#result == null")
	public Set<BillDTO> updateCachedList(int owner, Set<BillDTO> list) {return list;}

	@Transactional(propagation = Propagation.MANDATORY)
//	@CacheEvict(cacheNames = SETS, key = "#owner", beforeInvocation = true)
	@CacheEvict(cacheNames = SETS, key = "#owner")
	public void deleteCachedList(int owner) {}
	
	@Transactional(readOnly = true, noRollbackFor = Exception.class, propagation = Propagation.MANDATORY)
//	@Transactional(propagation = Propagation.NOT_SUPPORTED)
//	@Cacheable(cacheNames = BILLS, key = "#id", sync = true)
	@Cacheable(cacheNames = BILLS, key = "#id")
	public Bill getBill(int id) {
//		return jdbc.findById(id).get();
	    return jdbc.findById(id).orElseThrow(
	            () -> new EmptyResultDataAccessException("Bill not found with id: " + id, 1)
	        );
	}
	
	@Transactional(propagation = Propagation.MANDATORY)
	@CachePut(cacheNames = BILLS, key = "#result.id", unless = "#result == null")
	public Bill updateCachedBill(Bill bill) {return bill;}
	
}
