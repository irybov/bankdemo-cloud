package com.github.irybov.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jdbc.test.autoconfigure.DataJdbcTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import com.querydsl.core.types.ExpressionUtils;
import com.querydsl.core.types.Order;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.Predicate;
import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.PathBuilder;
import com.querydsl.sql.SQLQueryFactory;

@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql("/test-operations-h2.sql")
@DataJdbcTest
@TestPropertySource(properties = "spring.config.location=classpath:/")
class OperationJDBCTest {
	
	@Autowired
	private OperationJDBC jdbc;
//	@Autowired
//	private JdbcTemplate jdbcTemplate;
	@Autowired
	private SQLQueryFactory queryFactory;
	
	@ParameterizedTest
	@CsvSource({"1, 1, 3", "2, 2, 2", "3, 3, 3"})
	void test_findBySenderOrRecipientOrderByIdDesc(int sender, int recipient, int quantity) {
		
		Sort sort = Sort.by(Operation::getId).descending();
	    Comparator<Operation> compareById = Comparator.comparing(Operation::getId).reversed();
		
	    Slice<Operation> operations =
				jdbc.findBySenderOrRecipientOrderByIdDesc(sender, recipient, PageRequest.of(0, 10, sort));
	    
		assertThat(operations.getContent().size()).isEqualTo(quantity);
		assertThat(operations.getContent()).isSortedAccordingTo((compareById));
	}
	
	//@Execution(ExecutionMode.CONCURRENT)
	@ParameterizedTest
	@MethodSource("params")
	void test_findAllByFilters(int id, String action, Double minval, Double maxval,
			OffsetDateTime mindate, OffsetDateTime maxdate, int quantity) {
		
		OperationPage page = new OperationPage();
		Pageable pageable = PageRequest.of(page.getPageNumber(), page.getPageSize(),
				page.getSortDirection(), page.getSortBy());
		
		Timestamp dawn = null;
		if(mindate != null) dawn = Timestamp.valueOf(mindate.atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime());
		Timestamp dusk = null;
		if(maxdate != null) dusk = Timestamp.valueOf(maxdate.atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime());
		
		Predicate or = QPredicate.builder()
				.add(id, QOperations.operations.sender::eq)
				.add(id, QOperations.operations.recipient::eq)
				.buildOr();
		Predicate and = QPredicate.builder()
				.add(action, QOperations.operations.action::like)
//				.add(minval, maxval, QOperation.operation.amount::between)
				.add(minval, QOperations.operations.amount::goe)
				.add(maxval, QOperations.operations.amount::loe)
//				.add(mindate, maxdate, QOperation.operation.createdAt::between)
				.add(dawn, QOperations.operations.createdAt::goe)
				.add(dusk, QOperations.operations.createdAt::loe)
				.buildAnd();
		Predicate where = ExpressionUtils.allOf(or, and);
	
		PathBuilder<Operation> entityPath = 
				new PathBuilder<>(Operation.class, QOperations.operations.getMetadata());
		List<OrderSpecifier<?>> list = new LinkedList<>();
        for(Sort.Order order : pageable.getSort()) {
            PathBuilder<Object> path = entityPath.get(order.getProperty());
            list.add(new OrderSpecifier(Order.valueOf(order.getDirection().name()), path));
        }
        OrderSpecifier<?>[] array = list.toArray(new OrderSpecifier[list.size()]);
		
		List<Operation> operations = queryFactory
				.select(Projections.constructor(Operation.class, QOperations.operations.all()))
				.from(QOperations.operations)
				.where(where)
				.orderBy(array)
				.limit(pageable.getPageSize())
				.offset(pageable.getOffset())
				.fetch();
		Long total = queryFactory
				.select(Projections.constructor(Operation.class, QOperations.operations.all()))
				.from(QOperations.operations)
				.where(where)
				.fetchCount();
		
		Page<Operation> resultPage = new PageImpl<>(operations, pageable, total);
		
		assertThat(operations.size()).isEqualTo(quantity);		
		assertThat(resultPage.getContent().size()).isEqualTo(quantity);
		assertThat(total).isEqualTo(operations.size());		
	}
	
	private static Stream<Arguments> params() {
		return Stream.of(
				Arguments.of(1, Action.DEPOSIT.name().toLowerCase(), 100.00, 700.00,
						OffsetDateTime.now().minusDays(1L), OffsetDateTime.now().plusDays(1L), 1),
				Arguments.of(2, Action.TRANSFER.name().toLowerCase(), 200.00, 900.00,
						OffsetDateTime.now().minusDays(1L), OffsetDateTime.now().plusDays(1L), 2),
				Arguments.of(3, null, null, null, 
						OffsetDateTime.now().minusDays(1L), OffsetDateTime.now().plusDays(1L), 3),
				Arguments.of(3, null, 500.00, null, null, null, 2),
				Arguments.of(3, null, null, 700.00, null, null, 2),
				Arguments.of(0, null, null, null, OffsetDateTime.now().plusDays(1L), null, 0),
				Arguments.of(0, null, null, null, null, OffsetDateTime.now().minusDays(1L), 0),
				Arguments.of(0, null, null, null, null, null, 4)
			);
	}

	@Test
	void test_multiple_actions() {
		
		Operation.OperationBuilder builder = Operation.builder();
		Operation operation = builder
			.amount(0.00)
			.action(Action.EXTERNAL.name().toLowerCase())
			.currency("SEA")
			.createdAt(Timestamp.valueOf(OffsetDateTime.now()
					.atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()))
			.bank("Demo")
			.build();
		
		Operation entity = jdbc.save(operation);
		assertThat(entity.getId() == 1);
		assertThat(entity.getCurrency().equals("SEA"));
		assertThat(entity.getBank().equals("Demo"));
		
		Optional<Operation> optional = jdbc.findById(10L);
		assertThrows(NoSuchElementException.class, () -> optional.get());
		assertThatThrownBy(() -> optional.get()).isInstanceOf(NoSuchElementException.class);
		assertThatExceptionOfType(NoSuchElementException.class).isThrownBy(() -> optional.get());
		
		Sort sort = Sort.by(Operation::getId).descending();
		Slice<Operation> operations =
				jdbc.findBySenderOrRecipientOrderByIdDesc(4, 4, PageRequest.of(0, 10, sort));
		assertTrue(operations.isEmpty());
	}

}
