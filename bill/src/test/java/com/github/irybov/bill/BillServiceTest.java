package com.github.irybov.bill;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cloud.stream.function.StreamBridge;
// import org.springframework.cloud.stream.messaging.Source;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import com.github.irybov.shared.AccountRequest;
import com.github.irybov.shared.AccountResponse;
import com.github.irybov.shared.AccountServiceGrpc;
import com.github.irybov.shared.BillDTO;
import com.github.irybov.shared.BillSyncRequest;
import com.google.protobuf.Empty;

import io.grpc.Status;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
//@ExtendWith(MockitoExtension.class)
public class BillServiceTest {

	@Spy
	private BillMapperImpl mapStruct;
	@Mock
	private BillJDBC jdbc;
	@Mock
	private JdbcTemplate template;
	@Mock
	// private Source source;
	private StreamBridge streamBridge;
	@InjectMocks
	private BillService service;
	@Mock
	private BillService self;
	@Mock
	private AccountServiceGrpc.AccountServiceBlockingStub accountClient;
	
	private AutoCloseable autoClosable;
	private Bill bill;
	
	private BillDTO dto;
//	private static MessageBuilder<?> builder;
	
	@BeforeAll
	void prepare() {
		bill = new Bill("SEA", 0);
		bill.create();
//		builder = mock(MessageBuilder.class, Mockito.CALLS_REAL_METHODS);
	}	
	@BeforeEach
	void set_up() {
		autoClosable = MockitoAnnotations.openMocks(this);
		ReflectionTestUtils.setField(service, "self", self);
		service = new BillService(mapStruct, jdbc, template, streamBridge, self, accountClient);
		dto = mapStruct.toDTO(bill);
//		TransactionSynchronizationManager.initSynchronization();
	}
	
	@Test
	void can_create() {
	    String phone = "0000000000";
	    int ownerId = bill.getOwner();
	    BillDTO expectedDto = new BillDTO();
	    expectedDto.setId(0);

	    when(accountClient.getAccountInfo(AccountRequest.newBuilder().setPhone(phone).build()))
	            .thenReturn(AccountResponse.newBuilder().setId(ownerId).build());
	    when(accountClient.onBillCreated(any())).thenReturn(Empty.getDefaultInstance());
	    when(self.saveNewBill(bill.getCurrency(), ownerId)).thenReturn(expectedDto);

	    assertThat(service.create(bill.getCurrency(), phone))
	            .isSameAs(expectedDto);

	    verify(accountClient).getAccountInfo(AccountRequest.newBuilder().setPhone(phone).build());
	    verify(accountClient).onBillCreated(
	            BillSyncRequest.newBuilder().setOwner(ownerId).setBillId(ownerId).build()
	    );
	    verify(self).saveNewBill(bill.getCurrency(), ownerId);
	}
	@Test
	void can_save_new_bill() {
	    int ownerId = bill.getOwner();
	    when(self.getList(ownerId)).thenReturn(new LinkedHashSet<>());
	    bill.setId(0);
	    when(jdbc.save(any(Bill.class))).thenReturn(bill);

	    assertThat(service.saveNewBill(bill.getCurrency(), ownerId))
	            .isExactlyInstanceOf(BillDTO.class);

	    verify(jdbc).save(any(Bill.class));
	    verify(self).getList(ownerId);
	    verify(self).updateCachedList(eq(ownerId), anySet());
	    bill.setId(null);
	}
	
	@Test
	void create_throws_not_found_when_account_missing() {
	    String phone = "0000000000";
	    when(accountClient.getAccountInfo(any()))
	            .thenThrow(Status.NOT_FOUND.withDescription("Account not found").asRuntimeException());

	    assertThatThrownBy(() -> service.create("SEA", phone))
	            .isInstanceOf(ResponseStatusException.class)
	            .hasMessageContaining("404 NOT_FOUND");

	    verifyNoInteractions(jdbc);
	}
/*	
	@Test
	void can_get_one() {
		Optional<Bill> optional = Optional.of(bill);
		when(jdbc.findById(anyInt())).thenReturn(optional);
		assertThat(service.getBill(anyInt())).isExactlyInstanceOf(Bill.class);
		verify(jdbc).findById(anyInt());
	}
*/	
	@Test
	void can_get_dto() {
		when(self.getBill(anyInt())).thenReturn(bill);
//		Optional<Bill> optional = Optional.of(bill);
//		when(jdbc.findById(anyInt())).thenReturn(optional);
		assertThat(service.getOne(anyInt())).isExactlyInstanceOf(BillDTO.class);
//		verify(jdbc).findById(anyInt());
		verify(self).getBill(anyInt());
	}
	
	@Test
	void try_get_absent_one() {
		when(self.getBill(anyInt())).thenThrow(new NoSuchElementException());
//		Optional<Bill> optional = Optional.empty();
//		when(jdbc.findById(anyInt())).thenReturn(optional);
		assertThrows(NoSuchElementException.class, () -> service.getOne(anyInt()));
		assertThatThrownBy(() -> service.getOne(anyInt())).isInstanceOf(NoSuchElementException.class);
		assertThatExceptionOfType(NoSuchElementException.class).isThrownBy(() -> service.getOne(anyInt()));
//		verify(jdbc, times(3)).findById(anyInt());
		verify(self, times(3)).getBill(anyInt());
	}
	
	@Test
	void can_get_list() {
		
		final int size = new Random().nextInt(Byte.MAX_VALUE + 1);
		List<Bill> list = 
//				Collections.nCopies(size, bill).stream()
				Stream.generate(() -> new Bill("SEA", 0)).limit(size)
				.collect(Collectors.toList());
		int i = 0;
		for(Bill bill : list) bill.setId(++i);
		Set<Bill> bills = new LinkedHashSet<>(list);
		
		when(jdbc.findByOwner(anyInt())).thenReturn(bills);
//		List<BillDTO> results = service.getList(anyInt());
		Set<BillDTO> results = service.getList(anyInt());
		assertAll(
//				() -> assertThat(results).hasSameClassAs(new ArrayList<BillDTO>()), 
				() -> assertThat(results).hasSameClassAs(new LinkedHashSet<BillDTO>()), 
				() -> assertThat(results.size()).isEqualTo(size));
		verify(jdbc).findByOwner(anyInt());
	}
	
	@Test
	void try_get_empty_list() {
//		final int owner = new Random().nextInt();
//		when(jdbc.findByOwner(anyInt())).thenReturn(new LinkedList<Bill>());
		when(jdbc.findByOwner(anyInt())).thenReturn(new HashSet<Bill>());
		assertTrue(service.getList(anyInt()).isEmpty());
		verify(jdbc).findByOwner(anyInt());
	}
	
	@Test
	void can_change_status() {
		
		when(self.getBill(anyInt())).thenReturn(bill);
		when(self.getOne(anyInt())).thenReturn(dto);
		when(self.updateCachedDTO(any(BillDTO.class))).thenReturn(dto);
//		Optional<Bill> optional = Optional.of(bill);
//		when(jdbc.findById(anyInt())).thenReturn(optional);
		
		boolean isActive = true;
		when(template.queryForObject(anyString(), eq(Boolean.class), anyInt())).thenReturn(!isActive);
//		when(template.update(anyString(), anyInt())).thenReturn(1);
		when(template.update(anyString(), any(), anyInt())).thenReturn(1);
//		doNothing().when(template.update(anyString()));
		assertThat(service.changeStatus(1)).isFalse();
		verify(template).queryForObject(anyString(), eq(Boolean.class), anyInt());
//		verify(template).update(anyString(), anyInt());
		verify(template).update(anyString(), any(), anyInt());
		
//		verify(jdbc).findById(anyInt());
		verify(self).getBill(anyInt());
		verify(self).getOne(anyInt());
		verify(self).getList(anyInt());
		verify(self).updateCachedDTO(any(BillDTO.class));
		verify(self).updateCachedList(anyInt(), any(Set.class));
	}
	
	@Test
	void try_change_status() {
		
	    final int id = new Random().nextInt();
	    
//	    when(template.update(anyString(), eq(id))).thenReturn(0);
	    when(template.update(anyString(), any(), eq(id))).thenReturn(0);
	    assertThrows(EmptyResultDataAccessException.class, () -> service.changeStatus(id));
	    assertThatThrownBy(() -> service.changeStatus(id)).isInstanceOf(EmptyResultDataAccessException.class);
	    assertThatExceptionOfType(EmptyResultDataAccessException.class).isThrownBy(() -> service.changeStatus(id));
//	    verify(template, times(3)).update(anyString(), eq(id));
	    verify(template, times(3)).update(anyString(), any(), eq(id));
	    verifyNoMoreInteractions(template);
/*	    
		when(template.queryForObject(anyString(), eq(Boolean.class)))
			.thenThrow(new EmptyResultDataAccessException(1));
		assertThrows(EmptyResultDataAccessException.class, () -> service.changeStatus(id));
		assertThatThrownBy(() -> service.changeStatus(id)).isInstanceOf(EmptyResultDataAccessException.class);
		assertThatExceptionOfType(EmptyResultDataAccessException.class).isThrownBy(() -> service.changeStatus(id));
		verify(template, times(3)).queryForObject(anyString(), eq(Boolean.class));
*/		
	}
	
	@Test
	void can_update_balance() {
		
		// MessageChannel channel = Mockito.mock(MessageChannel.class);
		TransactionSynchronizationManager.initSynchronization();
//		List<Bill> bills = new LinkedList<>();
		Set<Bill> bills = new HashSet<>();
		Bill stub = new Bill("SEA", 0);
		stub.create();
		
		when(self.getOne(anyInt())).thenReturn(dto);
		Set<BillDTO> dtos = new HashSet<>(mapStruct.toSet(bills));
		when(self.getList(anyInt())).thenReturn(dtos);
		
		int billID = 0;
		int stubID = 9;
		double positive = 5.00;
		double negative = -15.00;
		Map<Integer, Double> data = new LinkedHashMap<>();
		
//		Optional<Bill> optional = Optional.of(bill);
//		when(jdbc.findById(anyInt())).thenReturn(optional);
		
		when(jdbc.findByIdIn(any(Set.class))).thenReturn(bills);
//		when(jdbc.findById(0)).thenReturn(Optional.of(bill));
//		when(jdbc.findById(9)).thenReturn(Optional.of(stub));
		when(jdbc.saveAll(any(Set.class))).thenReturn(bills);
		when(streamBridge.send(anyString(), any(Message.class))).thenReturn(true);
		// when(source.output()).thenReturn(channel);
		// when(channel.send(any(Message.class))).thenReturn(true);

		bill.setId(billID);
		bills.add(bill);
		data.put(billID, positive);
		service.updateBalance(data);
		TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
		assertEquals(5.00, bill.getBalance().setScale(2, RoundingMode.DOWN).doubleValue());
		
	    TransactionSynchronizationManager.clearSynchronization();
	    TransactionSynchronizationManager.initSynchronization();
		
		stub.setId(stubID);
		bills.add(stub);
		data.put(billID, negative);
		data.put(stubID, negative);
		service.updateBalance(data);
		TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
		assertEquals(-10.00, bill.getBalance().setScale(2, RoundingMode.DOWN).doubleValue());
		assertEquals(-15.00, stub.getBalance().setScale(2, RoundingMode.DOWN).doubleValue());
		
		verify(jdbc, times(2)).findByIdIn(any(Set.class));
//		verify(jdbc, times(3)).findById(anyInt());
		verify(jdbc, times(2)).saveAll(any(Set.class));
		
		verify(streamBridge, times(2)).send(anyString(), any(Message.class));
		// verify(source, times(2)).output();
		// verify(channel, times(2)).send(any(Message.class));
		
//		verify(jdbc, times(3)).findById(anyInt());
		verify(self, times(2)).getList(anyInt());
		verify(self, times(3)).getOne(anyInt());
		verify(self, times(3)).updateCachedBill(any(Bill.class));
		verify(self, times(3)).updateCachedDTO(any(BillDTO.class));
		verify(self, times(2)).updateCachedList(anyInt(), any(Set.class));
		
	    if (TransactionSynchronizationManager.isSynchronizationActive()) {
	    	TransactionSynchronizationManager.clearSynchronization();
	    }
	}
	
	@Test
	void can_delete() {
		
		Set<Bill> bills = new HashSet<>();
		Bill stub = new Bill("SEA", 0);
		stub.create();
		
		Set<BillDTO> dtos = new HashSet<>(mapStruct.toSet(bills));
		when(self.getList(anyInt())).thenReturn(dtos);
		doNothing().when(self).deleteCachedList(anyInt());
		
		when(self.getBill(anyInt())).thenReturn(bill);
		when(self.getOne(anyInt())).thenReturn(dto);
		
		int owner = service.deleteBill(1);
		assertEquals(bill.getOwner(), owner);
		
		verify(self).getBill(anyInt());
		verify(self).getOne(anyInt());
		verify(self).getList(anyInt());
		verify(self).deleteCachedList(anyInt());
	}
	@Test
	void can_notify_on_delete() {
		when(self.deleteBill(1)).thenReturn(0);
		when(accountClient.onBillDeleted(any())).thenReturn(Empty.getDefaultInstance());

		service.delete(1);

		verify(self).deleteBill(1);
		verify(accountClient).onBillDeleted(
				BillSyncRequest.newBuilder().setOwner(0).setBillId(1).build()
		);
	}
	
    @AfterEach
    void tear_down() throws Exception {
    	autoClosable.close();
    	service = null;
    	bill.setBalance(new BigDecimal(0.00));
//        if (TransactionSynchronizationManager.isSynchronizationActive()) {
//            TransactionSynchronizationManager.clearSynchronization();
//        }
    }
    @AfterAll
    void clear() {bill = null;}

}
