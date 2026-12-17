package com.github.irybov.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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
import org.springframework.data.domain.Example;
import org.springframework.data.domain.ExampleMatcher;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.repository.query.FluentQuery.FetchableFluentQuery;
import org.springframework.data.util.Streamable;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;

import com.hazelcast.core.HazelcastInstance;

@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
//@Sql("/test-accounts-h2.sql")
@DataJdbcTest
@TestPropertySource(properties = {
        "spring.config.location=classpath:/",
        "logging.level.org.springframework.jdbc.core.JdbcTemplate=DEBUG",
        "logging.level.org.springframework.jdbc.core.StatementCreatorUtils=TRACE"
})
@TestInstance(Lifecycle.PER_CLASS)
public class AccountJDBCTest {
	
    @MockitoBean
    private HazelcastInstance hazelcastInstance;

	@Autowired
	private AccountJDBC jdbc;
	
	@Autowired
	private DataSource dataSource;
	private ResourceDatabasePopulator populator;
	
	@BeforeAll
	void prepare() {		
		populator = new ResourceDatabasePopulator();
		populator.addScripts(new ClassPathResource("test-accounts-h2.sql"));
		populator.execute(dataSource);
	}
	
	@Test
	void can_save_new() {
		
		Account account = new Account();
		account.setCreatedAt(Timestamp.valueOf(OffsetDateTime.now()
				.atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()));
		account.setName("Kylie");
		account.setSurname("Bunbury");
		account.setPhone("4444444444");
		account.setEmail("bunbury@greenmail.io");
		account.setBirthday(LocalDate.of(1989, 01, 30));
		account.setPassword("blackmamba");
		account.setRoles(Collections.singleton(Role.CLIENT.getName()));
		
		account = jdbc.save(account);
		assertThat(account.isActive() == false);
		assertThat(account.getBills() == null);
		assertThat(account.getRoles().size() == 1);
		
		List<Account> accounts = (List<Account>) jdbc.findAll();
		assertThat(accounts.size() == 5);
	}
	
	@Test
	void can_get_one() {
		Account account = jdbc.findById(2).get();
		assertThat(account.getBills().size() == 2);
		assertThat(account.getRoles().size() == 1);
		
		account = jdbc.findByPhone("3333333333");
		assertThat(account.getBills().size() == 1);
		assertThat(account.getRoles().size() == 2);
	}
	
	@Test
	void try_get_absent_one() {
		Optional<Account> optional = jdbc.findById(5);
		assertThrows(NoSuchElementException.class, () -> optional.get());
		assertThatThrownBy(() -> optional.get()).isInstanceOf(NoSuchElementException.class);
		assertThatExceptionOfType(NoSuchElementException.class).isThrownBy(() -> optional.get());
		
		Account account = jdbc.findByPhone("4444444444");
		assertTrue(account == null);
	}
	
	@Test
	void can_get_all() {
		List<Account> accounts = Streamable.of(jdbc.findAll()).toList();
		assertThat(accounts.size() == 4);
	}
	
	@Test
	void can_slice_by_example() {

	    Sort sort = Sort.by(Account::getCreatedAt, Account::getId).descending();

	    Slice<Account> slice = jdbc.findBySurnameStartingWithIgnoreCase("h", PageRequest.of(0, 10, sort));

	    assertThat(slice.getNumberOfElements()).isEqualTo(1);
	    assertThat(slice.hasNext()).isFalse();
	}
	
	@Test
	void can_update() {
		
		Account account = jdbc.findByPhone("2222222222");
		assertThat(account.getBills() == null);
		Set<Integer> ids = IntStream.rangeClosed(4, 6).boxed().collect(Collectors.toSet());
		account.setBills(ids);
		account = jdbc.save(account);
		assertThat(account.getBills().size() == 3);
		
		account = jdbc.findById(4).get();
		assertThat(account.getBills().size() == 1);		
		account.getBills().add(7);
		account = jdbc.save(account);
		assertThat(account.getBills().size() == 2);
	}
	
	@AfterAll void clear() {
		populator.setScripts(new ClassPathResource("test-reset-table-h2.sql"));
		populator.execute(dataSource);
		populator = null;
	}
	
}
