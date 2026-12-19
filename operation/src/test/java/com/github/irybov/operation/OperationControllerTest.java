package com.github.irybov.operation;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.hamcrest.CoreMatchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.bind.MethodArgumentNotValidException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.type.CollectionType;

@WebMvcTest(OperationController.class)
@TestPropertySource(properties = "spring.config.location=classpath:/")
class OperationControllerTest {
	
	@MockitoBean
	private TransactionOperations txOps;
    @MockitoBean
    private DataSource dataSource;
	@MockitoBean
	private OperationService service;
	@Autowired
	private MockMvc mockMVC;
	@Autowired
	private ObjectMapper mapper;
	
	private static Operation operation;
	private static Operation.OperationBuilder builder;
	
	@BeforeAll
	static void prepare() {
//		operation = new Operation();
		builder = mock(Operation.OperationBuilder.class, Mockito.CALLS_REAL_METHODS);
		operation = builder
				.amount(0.00)
				.action("unknown")
				.currency("SEA")
				.createdAt(Timestamp.valueOf(OffsetDateTime.now()
						.atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()))
				.bank("Demo")
				.build();
	}

	@Test
	void can_save() throws Exception {
		
		doNothing().when(service).save(any(OperationDTO.class));
		
		mockMVC.perform(post("/operations")
				.contentType(MediaType.APPLICATION_JSON)
				.content(mapper.writeValueAsString(
						new OperationDTO(0.01, Action.EXTERNAL, "SEA", 4, 4, "Demo"))))
		.andExpect(status().isCreated());
		
		verify(service).save(any(OperationDTO.class));
	}
	
	@Test
	void fail_to_save() throws Exception {
		
		mockMVC.perform(post("/operations")
				.contentType(MediaType.APPLICATION_JSON)
				.content(mapper.writeValueAsString(
						new OperationDTO(-0.01, null, "coin", -4, 1_000_000_000, " "))))
		.andExpect(result -> assertThat
				(result.getResolvedException() instanceof MethodArgumentNotValidException).isTrue())
		.andExpect(status().isBadRequest())
		.andExpect(content().contentType(MediaType.APPLICATION_JSON))
		.andExpect(jsonPath("$").isArray())
		.andExpect(jsonPath("$.length()").value(6))
		.andExpect(jsonPath("$", hasItem("Amount of money should be higher than zero")))
		.andExpect(jsonPath("$", hasItem("Action must not be null")))
		.andExpect(jsonPath("$", hasItem("Currency code should be 3 capital characters length")))
		.andExpect(jsonPath("$", hasItem("Sender's bill number should be positive")))
		.andExpect(jsonPath("$", hasItem("Recepient's bill number should be less than 10 digits length")))
		.andExpect(jsonPath("$", hasItem("Bank's name must not be blank")));
		verifyNoInteractions(service);
		
	    String invalidJson = """
	            {
	                "amount": 0.01,
	                "action": "FANTASY",
	                "type": "SEA",
	                "count": 4,
	                "limit": 4,
	                "description": "Demo"
	            }
	            """;
		mockMVC.perform(post("/operations")
				.contentType(MediaType.APPLICATION_JSON)
				.content(invalidJson))
		.andExpect(result -> assertThat
				(result.getResolvedException() instanceof HttpMessageNotReadableException).isTrue())
		.andExpect(status().isBadRequest());
	}
	
	@Test
	void can_get_one() throws Exception {
		
//		Operation.OperationBuilder builder = Operation.builder();
//		Operation operation = builder
//			.amount(0.00)
//			.action("unknown")
//			.currency("SEA")
//			.createdAt(Timestamp.valueOf(OffsetDateTime.now()
//					.atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()))
//			.bank("Demo")
//			.build();
		
		when(service.getOne(anyLong())).thenReturn(operation);
		
		mockMVC.perform(get("/operations/{id}", "0"))
		.andExpect(status().isOk())
		.andExpect(content().contentType(MediaType.APPLICATION_JSON))
//		.andExpect(jsonPath("$.id").exists())
		.andExpect(jsonPath("$.createdAt").exists())
		.andExpect(jsonPath("$.amount").value(0.00))
		.andExpect(jsonPath("$.action").value("unknown"))
		.andExpect(jsonPath("$.bank").value("Demo"))
		.andExpect(jsonPath("$.currency").value("SEA"));
		
		verify(service).getOne(anyLong());
	}
	
	@Test
	void request_absent() throws Exception {
		
		when(service.getOne(anyLong())).thenThrow(new NoSuchElementException());
		
		mockMVC.perform(get("/operations/{id}", "0"))
		.andExpect(result -> assertThat
				(result.getResolvedException() instanceof NoSuchElementException).isTrue())
		.andExpect(status().isNotFound());
		
		verify(service).getOne(anyLong());
	}
	
	@Test
	void can_get_list() throws Exception {
		
		Pageable pageable = PageRequest.of(0, 10);
		final int size = new Random().nextInt(Byte.MAX_VALUE + 1);
		List<Operation> operations = Collections.nCopies(size, operation).stream().collect(Collectors.toList());
		Slice<Operation> slice = new SliceImpl<>(operations, pageable, true);
		
		when(service.getList(anyInt(), any(Pageable.class))).thenReturn(slice);
		
		mockMVC.perform(get("/operations/{id}/list", "0")
//		MvcResult result = mockMVC.perform(get("/operations/{id}/list", "0")
	            .param("page", "0")
	            .param("size", "10"))
		.andExpect(status().isOk())
		.andExpect(content().contentType(MediaType.APPLICATION_JSON))
		.andExpect(jsonPath("$.content").isArray())
		.andExpect(jsonPath("$.content.length()").value(size))
		.andExpect(jsonPath("$.last").value(false))
		.andReturn();
/*		
		String json = result.getResponse().getContentAsString();
		CollectionType collectionType = mapper.getTypeFactory()
				.constructCollectionType(List.class, Operation.class);
		List<Operation> list = mapper.readValue(json, collectionType);
		
		assertNotNull(list);
		assertEquals(size, list.size());
*/		
		verify(service).getList(anyInt(), any(Pageable.class));
	}
	
	@Test
	void try_get_empty_list() throws Exception {
		
		Pageable pageable = PageRequest.of(0, 10);
		
		when(service.getList(anyInt(), any(Pageable.class)))
		.thenReturn(new SliceImpl<>(new ArrayList<Operation>(), pageable, false));
		
		mockMVC.perform(get("/operations/{id}/list", "0")
		        .param("page", "0")
		        .param("size", "10"))
		.andExpect(status().isOk())
		.andExpect(content().contentType(MediaType.APPLICATION_JSON))
		.andExpect(jsonPath("$.content").isArray())
		.andExpect(jsonPath("$.content").isEmpty())
		.andExpect(jsonPath("$.last").value(true));
		
		verify(service).getList(anyInt(), any(Pageable.class));
	}
	
	@Test
	void can_get_page() throws Exception {
		
		Operation entity = new Operation();
		final int size = new Random().nextInt(Byte.MAX_VALUE + 1);
		List<Operation> operations = Collections.nCopies(size, entity).stream()
				.collect(Collectors.toList());
		Page<Operation> operationPage = new PageImpl<>(operations);
		
		when(service.getPage(anyInt(), anyString(), anyDouble(), anyDouble(),
				any(OffsetDateTime.class), any(OffsetDateTime.class), any(Pageable.class)))
				.thenReturn(operationPage);
		
		mockMVC.perform(get("/operations/{id}/page", "0")
						.param("action", "unknown")
						.param("minval", "0.01")
						.param("maxval", "0.02")
						.param("mindate", "1900-01-01")
						.param("maxdate", "2020-01-01")
						.param("sort", "amount,asc")
						.param("sort", "id,desc")
						.param("page", "0")
						.param("size", "0")
				)
			.andExpect(status().isOk())
//			.andExpect(jsonPath("$.pageable").exists())
//			.andExpect(jsonPath("$.sort").exists())
			.andExpect(jsonPath("$.content").exists())
			.andExpect(jsonPath("$.content").isArray())
			.andExpect(jsonPath("$.content.length()").value(operations.size()))
			.andExpect(jsonPath("$.page").exists())
			.andExpect(jsonPath("$.page.totalElements").isNumber())
			.andExpect(jsonPath("$.page.totalElements").value(operations.size()));
		
		verify(service).getPage(anyInt(), anyString(), anyDouble(), anyDouble(),
				any(OffsetDateTime.class), any(OffsetDateTime.class), any(Pageable.class));
	}
	
	@Test
	void get_page_with_invalid_sort_field_returns_400() throws Exception {
		when(service.getPage(anyInt(), isNull(), isNull(), isNull(), isNull(), isNull(), any(Pageable.class)))
				.thenThrow(new InvalidSortFieldException("Unsupported sort field: password"));

		mockMVC.perform(get("/operations/{id}/page", "0")
						.param("sort", "password,asc"))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.title").value("Invalid Request Parameter"))
				.andExpect(jsonPath("$.detail").value("Unsupported sort field: password"))
				.andExpect(jsonPath("$.timestamp").exists());

		verify(service).getPage(anyInt(), isNull(), isNull(), isNull(), isNull(), isNull(), any(Pageable.class));
	}

    @AfterAll
    static void clear() {
    	operation = null;
    	builder = null;
    }
	
}
