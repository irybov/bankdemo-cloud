package com.github.irybov.operation;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.Spy;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.client.RestTemplate;

import com.querydsl.core.types.Expression;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.Predicate;
import com.querydsl.sql.SQLQuery;
import com.querydsl.sql.SQLQueryFactory;

import tools.jackson.databind.ObjectMapper;

class OperationServiceTest {

	@Spy
	private ObjectMapper objectMapper;
	@Spy
	private OperationOutboxRepo repo;
	@Mock
	private OperationJDBC jdbc;
	@Mock
	private SQLQueryFactory queryFactory;
	@Spy
	private TransactionOperations txOps = TransactionOperations.withoutTransaction();
	@InjectMocks
	private OperationService service;

	private AutoCloseable autoClosable;
	
	private static Operation operation;	
	private static Operation.OperationBuilder builder;
	
	@BeforeAll
	static void prepare() {
		operation = new Operation();
		builder = mock(Operation.OperationBuilder.class, Mockito.CALLS_REAL_METHODS);
	}
	
	@BeforeEach
	void set_up() {
		autoClosable = MockitoAnnotations.openMocks(this);
		service = new OperationService(objectMapper, repo, jdbc, queryFactory, txOps);
	}
	
	@Test
	void can_save() {
		
		service.save(new OperationDTO(new Random().nextDouble(), Action.EXTERNAL, "SEA",
				new Random().nextInt(), new Random().nextInt(), "Demo"));
		
		verify(jdbc).save(any(Operation.class));
		verify(repo).save(any(OperationOutbox.class));
		verify(txOps).executeWithoutResult(any());
		verify(objectMapper).writeValueAsString(any(Map.class));
	}

	@Test
	void can_build() {
		String currency = "SEA";
		
		assertThat(service.construct(
				new OperationDTO(new Random().nextDouble(), Action.DEPOSIT, currency,
				new Random().nextInt(), new Random().nextInt(), "Demo"))).hasSameClassAs(operation);
		assertThat(service.construct(
				new OperationDTO(new Random().nextDouble(), Action.WITHDRAW, currency,
				new Random().nextInt(), new Random().nextInt(), "Demo"))).hasSameClassAs(operation);
		assertThat(service.construct(
				new OperationDTO(new Random().nextDouble(), Action.TRANSFER, currency,
				new Random().nextInt(), new Random().nextInt(), "Demo"))).hasSameClassAs(operation);
		assertThat(service.construct(
				new OperationDTO(new Random().nextDouble(), Action.EXTERNAL, currency,
				new Random().nextInt(), new Random().nextInt(), "Demo"))).hasSameClassAs(operation);
	}
	
	@Test
	void can_get_one() {
		Optional<Operation> result = Optional.of(operation);
		when(jdbc.findById(anyLong())).thenReturn(result);
		assertThat(service.getOne(anyLong())).isExactlyInstanceOf(Operation.class);
		verify(jdbc).findById(anyLong());
	}
	
	@Test
	void request_absent() {
		Optional<Operation> optional = Optional.empty();
		when(jdbc.findById(anyLong())).thenReturn(optional);
		assertThrows(NoSuchElementException.class, () -> service.getOne(anyLong()));
		assertThatThrownBy(() -> service.getOne(anyLong())).isInstanceOf(NoSuchElementException.class);
		assertThatExceptionOfType(NoSuchElementException.class).isThrownBy(() -> service.getOne(anyLong()));
		verify(jdbc, times(3)).findById(anyLong());
	}
	
	@Test
	void can_get_list() {
		
	    Pageable pageable = PageRequest.of(0, 10, Sort.by(Operation::getId).descending());
		final int size = new Random().nextInt(Byte.MAX_VALUE + 1);
		List<Operation> operations = Stream.generate(Operation::new)
				.limit(size)
				.collect(Collectors.toList());
	    Slice<Operation> slice = new SliceImpl<>(operations, pageable, true);
		final int id = new Random().nextInt();
		
		when(jdbc.findBySenderOrRecipientOrderByIdDesc(id, id, pageable))
			.thenReturn(slice);
		
		Slice<Operation> dtos = service.getList(id, pageable);
		assertAll(
				() -> assertThat(dtos).hasSameClassAs(new SliceImpl<Operation>(new ArrayList<Operation>())),
				() -> assertThat(dtos.getContent().size()).isEqualTo(operations.size()));
		
		verify(jdbc).findBySenderOrRecipientOrderByIdDesc(id, id, pageable);
	}
	
	@Test
	void try_get_empty_list() {
		
		Pageable pageable = PageRequest.of(0, 10, Sort.by(Operation::getId).descending());
		final int id = new Random().nextInt();
		
		when(jdbc.findBySenderOrRecipientOrderByIdDesc(id, id, pageable))
			.thenReturn(new SliceImpl<>(new ArrayList<Operation>(), pageable, true));
		
		assertTrue(service.getList(id, pageable).isEmpty());
		
		verify(jdbc).findBySenderOrRecipientOrderByIdDesc(id, id, pageable);
	}
	
	@Test
	@SuppressWarnings("unchecked")
	void can_get_page() {
		final int size = new Random().nextInt(Byte.MAX_VALUE + 1);
		final int id = new Random().nextInt();
		final double value = new Random().nextDouble();
		OperationPage page = new OperationPage();
		Pageable pageable = PageRequest.of(page.getPageNumber(), page.getPageSize(),
				page.getSortDirection(), page.getSortBy());

		List<Operation> expectedOperations = Stream.generate(Operation::new)
				.limit(size)
				.collect(Collectors.toList());

		SQLQuery<Operation> dataQuery = mock(SQLQuery.class, RETURNS_SELF);
		SQLQuery<Long> countQuery = mock(SQLQuery.class, RETURNS_SELF);

		when(queryFactory.select(any(Expression.class)))
				.thenReturn(dataQuery)
				.thenReturn(countQuery);
		when(dataQuery.fetch()).thenReturn(expectedOperations);
		when(countQuery.fetchOne()).thenReturn((long) size);

		Page<Operation> dtos = service.getPage(id, "unknown", value, value,
				OffsetDateTime.of(LocalDate.parse("1900-01-01"), LocalTime.MIN, ZoneOffset.UTC),
				OffsetDateTime.now(), pageable);

		assertThat(dtos).isInstanceOf(PageImpl.class);
		assertThat(dtos.getContent().size()).isEqualTo(expectedOperations.size());
		assertThat(dtos.getTotalElements()).isEqualTo(size);

		verify(dataQuery).orderBy(any(OrderSpecifier[].class));
		verify(dataQuery).limit(pageable.getPageSize());
		verify(dataQuery).offset(pageable.getOffset());
	}
	
	@Test
	void get_page_with_invalid_sort_throws_exception() {
		Pageable invalidPageable = PageRequest.of(0, 10, Sort.by("password"));

		assertThatThrownBy(() -> service.getPage(1, null, null, null, null, null, invalidPageable))
				.isInstanceOf(InvalidSortFieldException.class)
				.hasMessage("Unsupported sort field: password");
	}
	
	@AfterEach
    void tear_down() throws Exception {
    	autoClosable.close();
    	service = null;
    }

    @AfterAll
    static void clear() {
    	operation = null;
    	builder = null;
    }

}
