package com.github.irybov.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.net.URI;
import java.net.URISyntaxException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.crypto.SecretKey;
import javax.sql.DataSource;

import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.io.HttpClientConnectionManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.TestConfiguration;
// import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheDecorator;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.irybov.shared.AccountDTO;
import com.github.irybov.shared.AccountServiceGrpc;
import com.github.irybov.shared.BillDTO;
import com.github.irybov.shared.BillSyncRequest;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.hazelcast.client.HazelcastClient;
import com.hazelcast.client.config.ClientConfig;
import com.hazelcast.config.EvictionConfig;
import com.hazelcast.config.EvictionPolicy;
import com.hazelcast.config.InMemoryFormat;
import com.hazelcast.config.MaxSizePolicy;
import com.hazelcast.config.NearCacheConfig;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.internal.serialization.Data;
import com.hazelcast.spring.cache.HazelcastCacheManager;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = { 
	"TOKEN_SECRET_FILE=src/test/resources/token_secret.txt", 
	"wiremock.reset-mappings-after-each-test=true", 
    "hazelcast.cluster.name=dummy",
    "hazelcast.server.addresses=dummy"
})
@AutoConfigureWebTestClient
@Transactional
@TestInstance(Lifecycle.PER_CLASS)
@TestPropertySource(properties = "spring.config.location=classpath:/")
public class AppIT {
	
    @Autowired
    private CacheManager cacheManager;
    private static final int HAZELCAST_PORT = 5701;
    private static final String HAZELCAST_CONFIG = "hazelcast-server.xml";
    private static final GenericContainer<?> HAZELCAST_CONTAINER = new GenericContainer<>("hazelcast/hazelcast:5.7.0-slim")
            .withCopyFileToContainer(MountableFile.forClasspathResource(HAZELCAST_CONFIG), 
            		"/opt/hazelcast/config/" + HAZELCAST_CONFIG)
            .withEnv("HAZELCAST_CONFIG", "config/" + HAZELCAST_CONFIG)
            .withExposedPorts(HAZELCAST_PORT)
            .waitingFor(Wait.forListeningPort());
    static {HAZELCAST_CONTAINER.start();}
    private static String hazelcastAddress;
    @DynamicPropertySource
    static void hazelcastProperties(DynamicPropertyRegistry registry) {
        hazelcastAddress = HAZELCAST_CONTAINER.getHost() + ":" + HAZELCAST_CONTAINER.getMappedPort(HAZELCAST_PORT);
    }
    @TestConfiguration
    static class TestConfig {
    	
        @Bean
        @Primary
        public ClientConfig clientConfig() {
            ClientConfig config = new ClientConfig();
            config.setClusterName("flat");
            config.getNetworkConfig().addAddress(hazelcastAddress);
            
            NearCacheConfig nearCacheConfig = new NearCacheConfig("accounts") // Must match @Cacheable name (supports wildcards like "ref-*")
                    .setInMemoryFormat(InMemoryFormat.OBJECT) // Avoids deserialization on every local read
                    .setInvalidateOnChange(true) // Auto-evicts local entry when cluster map updates
                    .setTimeToLiveSeconds(0) // Max age in local Near Cache (0 = unlimited)
                    .setMaxIdleSeconds(0) // Evict if unread for 60s
                    .setEvictionConfig(new EvictionConfig()
                    .setEvictionPolicy(EvictionPolicy.LFU)
                    .setMaxSizePolicy(MaxSizePolicy.ENTRY_COUNT)
                    .setSize(50));
            config.addNearCacheConfig(nearCacheConfig);
            return config;
        }
/*        
        @Bean
        @Primary
        public HazelcastInstance hazelcastInstance() {
            return HazelcastClient.newHazelcastClient(clientConfig());
        }
        @Bean
        @Primary
        public CacheManager cacheManager() {
            return new HazelcastCacheManager(hazelcastInstance());
        }
*/        
        @Bean
        public CloseableHttpClient feignHttpClient() {
            return HttpClients.custom()
                    .disableAutomaticRetries()
                    .build();
        }
    }
        
	@Autowired
	// private TestRestTemplate testRestTemplate;
	private WebTestClient webTestClient;
	@Autowired
	private ObjectMapper mapper;
	@Autowired
	private Environment env;
	
	@Autowired
	private DataSource dataSource;
	private ResourceDatabasePopulator populator;
//	private MockRestServiceServer mockServer;
	@Autowired
	private CircuitBreakerRegistry circuitBreakerRegistry;
	private CircuitBreaker circuitBreaker;
	
	@Value("${server.address}")
	private String uri;
	@Value("${local.server.port}")
	private int port;
	
	private static WireMockServer wireMockServer;
	
    @Autowired
    private GrpcChannelFactory channels;
    private AccountServiceGrpc.AccountServiceBlockingStub blockingStub;
    @Autowired
    private AccountJDBC jdbc;
	
	@BeforeAll
	void prepare() {		
		populator = new ResourceDatabasePopulator();
		populator.addScripts(new ClassPathResource("test-accounts-h2.sql"));
		populator.execute(dataSource);
//		mockServer = MockRestServiceServer.createServer(restTemplate);
		wireMockServer = new WireMockServer(new WireMockConfiguration().bindAddress("localhost").port(8761));
		wireMockServer.start();
//		WireMock.configureFor("localhost", 8761);
		circuitBreaker =  circuitBreakerRegistry.circuitBreaker("bill");
	}
	@BeforeEach
	void set_up() {
		wireMockServer.resetRequests(); circuitBreaker.reset();
        if (blockingStub == null) {
            blockingStub = AccountServiceGrpc.newBlockingStub(channels.createChannel("default"));
        }
    }
	
	@Test
	void context_loading(ApplicationContext context) {
		assertThat(context).isNotNull();
		assertThat(HAZELCAST_CONTAINER.isRunning()).isTrue();
		
		// String path = "http://"+uri+":"+port;

		webTestClient.get()
		.uri("/swagger-ui/index.html")
		.exchange()
		.expectStatus().isOk()
		.expectHeader().contentType(MediaType.TEXT_HTML);
/* 		
		ResponseEntity<Void> response = 
				testRestTemplate.getForEntity(path + "/swagger-ui/", Void.class);
        assertThat(response.getStatusCode(), is(HttpStatus.OK));
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_HTML);
  */
		webTestClient.get()
		.uri("/v3/api-docs")
		.exchange()
		.expectStatus().isOk()
		.expectHeader().contentType(MediaType.APPLICATION_JSON);
/*   
        response = 
				testRestTemplate.getForEntity(path + "/v3/api-docs", Void.class);
        assertThat(response.getStatusCode(), is(HttpStatus.OK));
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
 */		
	}
	
	@Test
	void can_create() {
		
		Registration registration = new Registration();
		registration.setName("Kylie");
		registration.setSurname("Bunbury");
		registration.setPhone("4444444444");
		registration.setEmail("bunbury@greenmail.io");
		registration.setBirthday(LocalDate.of(1989, 01, 30));
		registration.setPassword("blackmamba");
		// HttpEntity<Registration> data = new HttpEntity<>(registration);

		webTestClient.post()
		.uri("/accounts")
//		.contentType(MediaType.APPLICATION_JSON)
		.bodyValue(registration)
		.exchange()
		.expectStatus().isCreated()
		.expectBody().isEmpty();
		// ResponseEntity<Void> response = 
		// 		testRestTemplate.exchange("/accounts", HttpMethod.POST, data, Void.class);
		// assertThat(response.getStatusCode(), is(HttpStatus.CREATED));
	}
	
	@Test
	void fail_to_create() {
		
		Registration registration = new Registration();
		registration.setName("a");
		registration.setSurname("");
		registration.setPhone("aaaaaaaaaa");
		registration.setEmail("a#mail.io");
		registration.setBirthday(LocalDate.of(2111, 01, 01));
		registration.setPassword("superb");
		// HttpEntity<Registration> data = new HttpEntity<>(registration);

		webTestClient.post()
		.uri("/accounts")
		.contentType(MediaType.APPLICATION_JSON)
		.bodyValue(registration)
		.exchange()
		.expectStatus().isBadRequest()
		.expectBody(new ParameterizedTypeReference<List<String>>(){})
		.consumeWith(response -> {
			List<String> list = response.getResponseBody();
			assertThat(list.size(), is(10));
			assertThat(list.contains("Name should be 2-20 chars length"), is(true));
			assertThat(list.contains("Please input name like Xx"), is(true));
			assertThat(list.contains("Surname must not be blank"), is(true));
			assertThat(list.contains("Surname should be 2-40 chars length"), is(true));
			assertThat(list.contains("Please input surname like Xx or Xx-Xx"), is(true));
			assertThat(list.contains("Please input phone number like a row of 10 digits"), is(true));
			assertThat(list.contains("Email address is not valid"), is(true));
			assertThat(list.contains("Email address should be 10-60 symbols length"), is(true));
			assertThat(list.contains("Birthday can't be future time"), is(true));
			assertThat(list.contains("Password should be 10-60 symbols length"), is(true));
		});
		// ResponseEntity<List<String>> violations = 
		// 		testRestTemplate.exchange("/accounts", HttpMethod.POST, data, 
		// 				new ParameterizedTypeReference<List<String>>(){});
	}
	
	@Test
	void can_get_token() {
		
		HttpHeaders headers = new HttpHeaders();
		headers.set("Login", "3333333333:gingerchick");
		// HttpEntity<HttpHeaders> entity = new HttpEntity<>(headers);

		HttpHeaders response = webTestClient.head()
        .uri("/accounts")
		.headers(h -> h.addAll(headers))
        .exchange()
		.expectStatus().isOk()
        .returnResult(Void.class)
        .getResponseHeaders();
		// ResponseEntity<Void> response = 
		// 		testRestTemplate.exchange("/accounts", HttpMethod.HEAD, entity, Void.class);
		// assertThat(response.getStatusCode(), is(HttpStatus.OK));
		// assertThat(response.getHeaders().containsKey("Token"), is(true));
		
		String jwt = response.getFirst("Token");
		String tokenSecret = env.getProperty("token.secret");
		byte[] secretKeyBytes = tokenSecret.getBytes();
		SecretKey secretKey = Keys.hmacShaKeyFor(secretKeyBytes);
		
		JwtParser parser = Jwts.parser()
                .verifyWith(secretKey)
                .build();
		Jws<Claims> parsedToken = 
				parser.parseSignedClaims(jwt);
		Collection<String> scopes = ((Claims) parsedToken.getPayload()).get("scope", Collection.class);
		
		assertThat(scopes.size(), is(2));
	}
	
	@Test
	void try_bad_login() {
		
		// HttpEntity<HttpHeaders> entity = new HttpEntity<>(headers);
		webTestClient.head()
        .uri("/accounts")
        .header("Login", "00000:super")
        .exchange()
		.expectStatus().isBadRequest()
        .expectHeader().valueEquals("Error-Message", "Header should match pattern")
        .expectBody().isEmpty();
		
		// .consumeWith(response -> {
		// 	List<String> list = response.getResponseBody();
		// 	assertThat(list.size(), is(1));
		// 	assertThat(list.contains("Header should match pattern"), is(true));
		// });
		// ResponseEntity<List<String>> violations = 
		// 		testRestTemplate.exchange("/accounts", HttpMethod.HEAD, entity, 
		// 				new ParameterizedTypeReference<List<String>>(){});
		// assertThat(violations.getStatusCode(), is(HttpStatus.BAD_REQUEST));
		// assertThat(violations.getHeaders().containsKey("Token"), is(false));
//		assertThat(list.size(), is(1));
//		assertThat(list.contains("Header should match pattern"), is(true));
	}
	
	@Test
	void try_wrong_password() {
		
		// HttpEntity<HttpHeaders> entity = new HttpEntity<>(headers);
		webTestClient.head()
        .uri("/accounts")
        .header("Login", "3333333333:gingerfreak")
        .exchange()
		.expectStatus().isUnauthorized()
        .expectHeader().valueEquals("Error-Message", "Wrong password provided")
        .expectBody().isEmpty();
		// .expectBody(String.class)
		// .isEqualTo("Wrong password provided");
		// ResponseEntity<String> response = 
		// 		testRestTemplate.exchange("/accounts", HttpMethod.HEAD, entity, String.class);
		// assertThat(response.getStatusCode(), is(HttpStatus.UNAUTHORIZED));
		// assertThat(response.getHeaders().containsKey("Token"), is(false));
//		assertThat(response.contains("Wrong password provided"), is(true));
	}
	
	@Test
	void request_disabled(@Autowired AccountService accountService) {
        // 1. Modify data via accountService.update() inside the active @Transactional test context
        Account account = jdbc.findByPhone("3333333333");
        account.setActive(false);
        accountService.update(account);

        // 2. Commit and close the test transaction:
        //    - Persists isActive=false to DB
        //    - Triggers TransactionAwareCacheManagerProxy afterCommit to update @CachePut(ACCOUNTS)
        TestTransaction.flagForCommit();
        TestTransaction.end();

        try {
            webTestClient.head()
                .uri("/accounts")
                .header("Login", "3333333333:gingerchick")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().valueEquals("Error-Message", "Account has been disabled")
                .expectBody().isEmpty();
        }
        finally {
            // 3. Start a new transaction to restore both DB and cache state for other tests
            TestTransaction.start();
            account = jdbc.findByPhone("3333333333");
            account.setActive(true);
            accountService.update(account);
            TestTransaction.flagForCommit();
            TestTransaction.end();
        }
	}
	
	@Test
	void can_get_one() throws JsonProcessingException, URISyntaxException {
		
		final int size = new Random().nextInt(Byte.MAX_VALUE + 1);
		List<BillDTO> bills = Stream.generate(() -> new BillDTO())
				.peek(e -> e.setCurrency("SEA"))
				.limit(size)
				.collect(Collectors.toList());
		int i = 1;
		for(BillDTO bill : bills) {bill.setId(i++);}
		Set<BillDTO> list = new HashSet<>(bills);
/*		
	    mockServer.expect(ExpectedCount.once(), requestTo(new URI("http://BILL/bills/2/list")))
	    .andExpect(method(HttpMethod.GET))
	    .andRespond(withStatus(HttpStatus.OK)
	    .contentType(MediaType.APPLICATION_JSON)
	    .body(mapper.writeValueAsString(bills)));
*/	    
	    String requestURI = "/bills/2/list";
	    wireMockServer.stubFor(WireMock.get(WireMock.urlEqualTo(requestURI))
				.willReturn(WireMock.aResponse()
				.withStatus(HttpStatus.OK.value())
				.withBody(mapper.writeValueAsString(list))
				.withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)));
/*	    
		HttpHeaders headers = new HttpHeaders();
		headers.set("Login", "1111111111:supervixen");
		HttpEntity<HttpHeaders> entity = new HttpEntity<>(headers);		
		ResponseEntity<Void> result = 
				testRestTemplate.exchange("/accounts/login", HttpMethod.HEAD, entity, Void.class);
		String jwt = result.getHeaders().get("Token").get(0);
		
		headers = new HttpHeaders();
		headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + jwt);
		entity = new HttpEntity<>(headers);
*/		
		AccountDTO response = webTestClient.get()
		.uri("/accounts/1111111111")
		.exchange()
		.expectStatus().isOk()
		.expectHeader().contentType(MediaType.APPLICATION_JSON)
		.returnResult(AccountDTO.class)
		.getResponseBody()
		.blockFirst();
		// ResponseEntity<AccountDTO> response = 
		// 		testRestTemplate.getForEntity("/accounts/1111111111", AccountDTO.class);
		// assertThat(response.getStatusCode(), is(HttpStatus.OK));
//	    assertThat(response.getId(), is(2));
//	    assertThat(response.getCreatedAt(), notNullValue(Timestamp.class));
		assertThat(response, notNullValue(AccountDTO.class));
	    assertThat(response.getUpdatedAt(), notNullValue(Timestamp.class));
	    assertThat(response.getBirthday(), notNullValue(LocalDate.class));
	    assertThat(response.getName(), is("Kae"));
	    assertThat(response.getSurname(), is("Yukawa"));
	    assertThat(response.getPhone(), is("1111111111"));
	    assertThat(response.getEmail(), is("yukawa@greenmail.io"));
	    assertThat(response.getBills(), notNullValue());
	    assertThat(response.getBills().size(), is(size));
	    assertThat(response.isActive(), is(true));
	    assertThat(response.isBillsUnavailable(), is(false));
	    
//	    mockServer.verify();
//	    mockServer.reset();
	    wireMockServer.verify(WireMock.exactly(1), WireMock.getRequestedFor(WireMock.urlEqualTo(requestURI)));
	}
	
	@Test
	void request_absent() {

		webTestClient.get()
		.uri("/accounts/5555555555")
		.exchange()
		.expectStatus().isNotFound()
		.expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
		.expectBody(String.class)
		.value(body -> {assertTrue(body.contains("Account with phone 5555555555 not found"));});
		
		// ResponseEntity<String> response = 
		// 		testRestTemplate.getForEntity("/accounts/5555555555", String.class);
		// assertThat(response.getStatusCode(), is(HttpStatus.NOT_FOUND));
		// assertThat(response.contains("Account with phone 5555555555 not found"), is(true));
//		assertThat(response.hasBody(), is(false));
/*		
		assertThat(response.hasBody(), is(true));
		assertThat(response.getCreatedAt(), nullValue());
	    assertThat(response.getUpdatedAt(), nullValue());
	    assertThat(response.getBirthday(), nullValue());
	    assertThat(response.getName(), nullValue());
	    assertThat(response.getSurname(), nullValue());
	    assertThat(response.getPhone(), nullValue());
	    assertThat(response.getEmail(), nullValue());
	    assertThat(response.getBills(), nullValue());
	    assertThat(response.isActive(), is(false));
*/	    
	}
	
	@Test
	void can_work_on_error() {
		
		String requestURI = "/bills/3/list";
		wireMockServer.stubFor(WireMock.get(WireMock.urlEqualTo(requestURI))
		        .willReturn(WireMock.aResponse()
		        .withStatus(HttpStatus.SERVICE_UNAVAILABLE.value())));
		
		AccountDTO response = webTestClient.get()
			    .uri("/accounts/2222222222")
			    .exchange()
			    .expectStatus().isOk()
			    .expectHeader().contentType(MediaType.APPLICATION_JSON)
			    .expectBody(AccountDTO.class)
			    .returnResult()
			    .getResponseBody();

		assertThat(response, notNullValue(AccountDTO.class));
	    assertThat(response.getUpdatedAt(), nullValue());
	    assertThat(response.getBirthday(), notNullValue(LocalDate.class));
	    assertThat(response.getName(), is("Hannah"));
	    assertThat(response.getSurname(), is("Waddingham"));
	    assertThat(response.getPhone(), is("2222222222"));
	    assertThat(response.getEmail(), is("waddingham@greenmail.io"));
	    assertThat(response.getBills(), notNullValue());
	    assertThat(response.getBills().isEmpty(), is(true));
	    assertThat(response.isActive(), is(true));
	    assertThat(response.isBillsUnavailable(), is(true));
	    
//	    wireMockServer.getAllServeEvents().forEach(e ->
//	    System.out.println("REQ: " + e.getRequest().getLoggedDate() + " | headers=" + e.getRequest().getHeaders()));
	    
	    wireMockServer.verify(WireMock.exactly(1), WireMock.getRequestedFor(WireMock.urlEqualTo(requestURI)));
	    assertThat(circuitBreaker.getState(), is(CircuitBreaker.State.CLOSED));
	}

	@Test
	void can_work_on_fault() {
		
		String requestURI = "/bills/3/list";
		wireMockServer.stubFor(WireMock.get(WireMock.urlEqualTo(requestURI))
		        .willReturn(WireMock.aResponse()
		        .withStatus(HttpStatus.BAD_REQUEST.value())));
		
		AccountDTO response = webTestClient.get()
			    .uri("/accounts/2222222222")
			    .exchange()
			    .expectStatus().isOk()
			    .expectHeader().contentType(MediaType.APPLICATION_JSON)
			    .expectBody(AccountDTO.class)
			    .returnResult()
			    .getResponseBody();

		assertThat(response, notNullValue(AccountDTO.class));
	    assertThat(response.getUpdatedAt(), nullValue());
	    assertThat(response.getBirthday(), notNullValue(LocalDate.class));
	    assertThat(response.getName(), is("Hannah"));
	    assertThat(response.getSurname(), is("Waddingham"));
	    assertThat(response.getPhone(), is("2222222222"));
	    assertThat(response.getEmail(), is("waddingham@greenmail.io"));
	    assertThat(response.getBills(), notNullValue());
	    assertThat(response.getBills().isEmpty(), is(true));
	    assertThat(response.isActive(), is(true));
	    assertThat(response.isBillsUnavailable(), is(true));
	    
	    wireMockServer.verify(WireMock.exactly(1), WireMock.getRequestedFor(WireMock.urlEqualTo(requestURI)));
	    assertThat(circuitBreaker.getState(), is(CircuitBreaker.State.CLOSED));
	}
	
	@Test
	void can_get_cached_bills() {
		
//		final int size = new Random().nextInt(Byte.MAX_VALUE + 1);
		final int size = ThreadLocalRandom.current().nextInt(1, 11);
		List<BillDTO> bills = Stream.generate(() -> new BillDTO())
				.peek(e -> e.setCurrency("SEA"))
				.limit(size)
				.collect(Collectors.toList());
		int i = 1;
		for(BillDTO bill : bills) bill.setId(i++);
		Set<BillDTO> list = new HashSet<>(bills);
		
		Cache cache = ((TransactionAwareCacheDecorator) cacheManager.getCache("kits")).getTargetCache();
		cache.put(3, BillsResult.success(list));
		
		AccountDTO response = webTestClient.get()
		.uri("/accounts/2222222222")
		.exchange()
		.expectStatus().isOk()
		.expectHeader().contentType(MediaType.APPLICATION_JSON)
		.returnResult(AccountDTO.class)
		.getResponseBody()
		.blockFirst();
		
		assertThat(response, notNullValue(AccountDTO.class));
	    assertThat(response.getUpdatedAt(), nullValue());
	    assertThat(response.getBirthday(), notNullValue(LocalDate.class));
	    assertThat(response.getName(), is("Hannah"));
	    assertThat(response.getSurname(), is("Waddingham"));
	    assertThat(response.getPhone(), is("2222222222"));
	    assertThat(response.getEmail(), is("waddingham@greenmail.io"));
	    assertThat(response.getBills(), notNullValue());
	    assertThat(response.getBills().isEmpty(), is(false));
	    assertThat(response.isActive(), is(true));
	    assertThat(response.isBillsUnavailable(), is(false));
	    
	    cache.evictIfPresent(3);
	    wireMockServer.verify(WireMock.exactly(0), WireMock.getRequestedFor(WireMock.urlEqualTo("/bills/3/list")));
	}
	
	@Test
	void can_get_all() {
/*		
		HttpHeaders headers = new HttpHeaders();
		headers.set(HttpHeaders.AUTHORIZATION, "jwt");
		HttpEntity<HttpHeaders> entity = new HttpEntity<>(headers);
*/		
		webTestClient.get()
		.uri("/accounts")
		.exchange()
		.expectStatus().isOk()
		.expectHeader().contentType(MediaType.APPLICATION_JSON)
		.expectBody(new ParameterizedTypeReference<Set<AccountDTO>>(){})
		.value(itemSet -> {assertThat(itemSet).hasSize(5);});
		// ResponseEntity<List<AccountDTO>> response = 
		// 		testRestTemplate.exchange("/accounts", HttpMethod.GET, 
		// 		null, new ParameterizedTypeReference<List<AccountDTO>>(){});
		// assertThat(response.getStatusCode(), is(HttpStatus.OK));
		// assertThat(response.size(), is(5));
	}
	
	@Test
	void can_change_password() {
		
		UriComponentsBuilder uriBuilder = 
				UriComponentsBuilder.fromUriString("/accounts/0000000000")
    	        .queryParam("password", "terminator");

		webTestClient.patch()
		.uri(uriBuilder.toUriString())
		.exchange()
		.expectStatus().isOk();
		// ResponseEntity<Void> response = 
		// 		testRestTemplate.exchange(uriBuilder.toUriString(), HttpMethod.PATCH, 
		// 		null, Void.class);
		// assertThat(response.getStatusCode(), is(HttpStatus.OK));
	}
	
	@Test
	void try_invalid_password() {
		
		UriComponentsBuilder uriBuilder = 
				UriComponentsBuilder.fromUriString("/accounts/0000000000")
    	        .queryParam("password", " ");

		webTestClient.patch()
		.uri(uriBuilder.toUriString())
		.exchange()
		.expectStatus().isBadRequest()
		.expectHeader().contentType(MediaType.APPLICATION_JSON)
		.expectBody(new ParameterizedTypeReference<List<String>>(){})
		.consumeWith(response -> {
			List<String> list = response.getResponseBody();
			assertThat(list.size(), is(1));
			// assertThat(list.contains("Password must not be blank"), is(true));
			assertThat(list.contains("Password should be 10-60 symbols length"), is(true));
		});
// 		ResponseEntity<List<String>> violations = 
// 				testRestTemplate.exchange(uriBuilder.toUriString(), HttpMethod.PATCH, 
// 				null, new ParameterizedTypeReference<List<String>>(){});
//         assertThat(violations.getStatusCode(), is(HttpStatus.BAD_REQUEST));
//         assertThat(list.size(), is(1));
// //        assertThat(list.size(), is(2));
// //        assertThat(list.contains("Password must not be blank"), is(true));
//         assertThat(list.contains("Password should be 10-60 symbols length"), is(true));
	}
	
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED) // Allows gRPC worker thread to see committed rows
    void can_add_bill() {
        // Arrange: fetch Kae Yukawa (already committed by migration with bills =)
        Account kae = jdbc.findByPhone("1111111111");
        // Act
        blockingStub.onBillCreated(BillSyncRequest.newBuilder()
                .setOwner(kae.getId())
                .setBillId(99)
                .build());
        // Assert
        Account updated = jdbc.findById(kae.getId()).orElseThrow();
        assertEquals(Set.of(1, 2, 99), updated.getBills());
        
        Cache accountsCache = cacheManager.getCache("accounts");
        Account cached = accountsCache.get("1111111111", Account.class);
        assertNotNull(cached);
        assertEquals(Set.of(1, 2, 99), cached.getBills());
    }
    
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void select_abscent() {
        int nonExistingOwnerId = 999999;

        StatusRuntimeException ex = assertThrows(StatusRuntimeException.class, () ->
                blockingStub.onBillCreated(BillSyncRequest.newBuilder()
                        .setOwner(nonExistingOwnerId)
                        .setBillId(99)
                        .build())
        );
        // Because AccountGrpcService.onBillCreated does not catch ResponseStatusException,
        // gRPC maps the unhandled exception to Status.Code.UNKNOWN (until you add a try/catch or @GrpcAdvice)
        assertEquals(Status.Code.UNKNOWN, ex.getStatus().getCode());
    }
	
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void can_delete_bill() {
        // Arrange: fetch Ella Hughes (already committed with bills =)
        Account ella = jdbc.findByPhone("3333333333");
        // Act
        blockingStub.onBillDeleted(BillSyncRequest.newBuilder()
                .setOwner(ella.getId())
                .setBillId(3)
                .build());
        // Assert
        Account updated = jdbc.findById(ella.getId()).orElseThrow();
        assertTrue(updated.getBills() == null || updated.getBills().isEmpty());
        
        Cache accountsCache = cacheManager.getCache("accounts");
        assertNotNull(accountsCache);
        Account cached = accountsCache.get("3333333333", Account.class);
        assertNotNull(cached);
        assertFalse(cached.getBills() != null && cached.getBills().contains(3));
    }
    
    @AfterEach
    void restoreSeededBillsAndCache() {
        Cache accountsCache = cacheManager.getCache("accounts");

        Account kae = jdbc.findByPhone("1111111111");
        if (kae != null && !Set.of(1, 2).equals(kae.getBills())) {
            kae.setBills(Set.of(1, 2));
            jdbc.save(kae);
            if (accountsCache != null) {
                accountsCache.evict("1111111111");
            }
        }

        Account ella = jdbc.findByPhone("3333333333");
        if (ella != null && !Set.of(3).equals(ella.getBills())) {
            ella.setBills(Set.of(3));
            jdbc.save(ella);
            if (accountsCache != null) {
                accountsCache.evict("3333333333");
            }
        }
    }

	@AfterAll void clear() {
		populator = null;
		wireMockServer.shutdownServer();
		cacheManager.getCacheNames()
		.forEach(cacheName -> {
			var cache = cacheManager.getCache(cacheName);
			if (cache != null) cache.clear();
		});
		if(HAZELCAST_CONTAINER.isRunning()) HAZELCAST_CONTAINER.stop();
	}
	
}
