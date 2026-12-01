package com.github.irybov.bill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jdbc.test.autoconfigure.DataJdbcTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;

import com.hazelcast.core.HazelcastInstance;

@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
//@Sql("/test-bill-h2.sql")
@DataJdbcTest
@TestPropertySource(properties = "spring.config.location=classpath:/")
@TestInstance(Lifecycle.PER_CLASS)
public class BillJDBCTest {
	
    @MockitoBean
    private HazelcastInstance hazelcastInstance;

	@Autowired
	private BillJDBC jdbc;
	@Autowired
	private JdbcTemplate template;
	
	@Autowired
	private DataSource dataSource;
	private ResourceDatabasePopulator populator;
	
	@BeforeAll
	void prepare() {		
		populator = new ResourceDatabasePopulator();
		populator.addScripts(new ClassPathResource("test-bill-h2.sql"));
		populator.execute(dataSource);
	}
	
	@Test
	void can_create() {
		
		Bill bill = new Bill("SEA", 0);
		bill.create();
		bill = jdbc.save(bill);
		assertThat(bill.getId() == 2);
		assertThat(bill.getCurrency().equals("SEA"));
		assertThat(bill.getBalance() == BigDecimal.valueOf(0.00));
	}
	
	@Test
	void can_get_one() {
		Bill bill = jdbc.findById(1).get();
		assertThat(bill.getCurrency().equals("USD"));
		assertThat(bill.getBalance() == BigDecimal.valueOf(10.00));
	}
	
	@Test
	void try_get_absent_one() {
		Optional<Bill> optional = jdbc.findById(5);
		assertThrows(NoSuchElementException.class, () -> optional.get());
		assertThatThrownBy(() -> optional.get()).isInstanceOf(NoSuchElementException.class);
		assertThatExceptionOfType(NoSuchElementException.class).isThrownBy(() -> optional.get());
	}
	
	@Test
	void can_get_list() {
//		List<Bill> bills = jdbc.findByOwner(1);
		Set<Bill> bills = jdbc.findByOwner(1);
		assertThat(bills.size() == 2);
	}
	
	@Test
	void try_get_empty_list() {
//		List<Bill> bills = jdbc.findByOwner(5);
		Set<Bill> bills = jdbc.findByOwner(1);
		assertThat(bills.isEmpty());
	}
	
	@Test
	void can_change_status() {
		
		String select = String.format("SELECT is_active FROM bankdemo.bills WHERE id = %d", 1);
		boolean isActive = template.queryForObject(select, Boolean.class);
		assertThat(isActive == true);
		
		isActive = false;
		String update = String.format("UPDATE bankdemo.bills SET is_active = %b WHERE id = %d", isActive, 1);
		template.update(update);
		
		select = String.format("SELECT is_active FROM bankdemo.bills WHERE id = %d", 1);
		isActive = template.queryForObject(select, Boolean.class);
		assertThat(isActive == false);
	}
	
	@Test
	void try_change_status() {
		String select = String.format("SELECT is_active FROM bankdemo.bills WHERE id = %d", 5);
		assertThrows(EmptyResultDataAccessException.class, () -> template.queryForObject(select, Boolean.class));
	}
	
	@Test
	void can_update_balance() {
		
		Bill tempBill = new Bill("USD", 5);
		tempBill.create();
		tempBill = jdbc.save(tempBill);
		int tempId = tempBill.getId();
		
		Map<Integer, Double> data = new LinkedHashMap<>();
		data.put(1, 5.00);
		data.put(tempId, 1.00);
		
		Set<Bill> bills = jdbc.findByIdIn(data.keySet());
		assertThat(bills).hasSize(2);
		bills.forEach(bill -> bill.update(data.get(bill.getId())));
//		assertThat(bills.iterator().next().getBalance().doubleValue() == 15.00).isTrue();
		
		jdbc.saveAll(bills);		
		Bill bill = jdbc.findById(1).get();
		assertThat(bill.getBalance().doubleValue() == 15.00).isTrue();
		
		bill.update(-20.00);
		bill = jdbc.save(bill);
		assertThat(bill.getBalance().doubleValue() == -5.00).isTrue();
		
		tempBill = jdbc.findById(tempId).get();
		assertThat(tempBill.getBalance().doubleValue() == 1.00).isTrue();
	}
	
	@Test
	void can_delete() {
		jdbc.deleteById(1);
		jdbc.deleteById(2);
//		List<Bill>bills = jdbc.findByOwner(1);
		Set<Bill> bills = jdbc.findByOwner(1);
		assertThat(bills.isEmpty());
	}
	
	@AfterAll void clear() {populator = null;}
	
}
