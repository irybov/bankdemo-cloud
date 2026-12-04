package com.github.irybov.bill;

import java.time.Duration;

// import org.infinispan.client.hotrod.RemoteCacheManager;
// import org.infinispan.client.hotrod.configuration.ConfigurationBuilder;
// import org.infinispan.spring.remote.provider.SpringRemoteCacheManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.cache.autoconfigure.metrics.CacheMetricsAutoConfiguration;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.context.annotation.Bean;
import org.springframework.grpc.client.GlobalClientInterceptor;
import org.springframework.grpc.client.ImportGrpcClients;
import org.springframework.grpc.client.interceptor.DefaultDeadlineSetupClientInterceptor;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import com.github.irybov.shared.AccountServiceGrpc;
import com.hazelcast.client.HazelcastClient;
import com.hazelcast.client.config.ClientConfig;
import com.hazelcast.core.HazelcastInstance;
//import com.hazelcast.spring.ExposeHazelcastObjects;
//import com.hazelcast.spring.boot.HazelcastBoot4ObjectExtractionAutoConfiguration;
import com.hazelcast.spring.cache.HazelcastCacheManager;

import io.grpc.ClientInterceptor;

// @SpringBootApplication(exclude = {CacheMetricsAutoConfiguration.class})
@SpringBootApplication
//@SpringBootApplication(exclude = HazelcastBoot4ObjectExtractionAutoConfiguration.class)
@EnableDiscoveryClient
@EnableCaching(order = 0)
@EnableTransactionManagement(order = 1)
@ImportGrpcClients(target = "account-service", types = AccountServiceGrpc.AccountServiceBlockingStub.class)
// @ExposeHazelcastObjects(unexposeAll = true)
public class App
{
//	@Value("${hazelcast.cluster.name}") String cluster;
//	@Value("${hazelcast.server.addresses}") String[] addresses;
    // @Value("#{ '${infinispan.client.hotrod.server_list}'.split(':')[0] }")
	// private String host;
	// @Value("#{ T(Integer).parseInt('${infinispan.client.hotrod.server_list}'.split(':')[1]) }")
	// private int port;
    public static void main( String[] args )
    {
    	SpringApplication.run(App.class, args);
    }
/*    
    @Bean
    @GlobalClientInterceptor
    public ClientInterceptor defaultDeadlineInterceptor() {
        return new DefaultDeadlineSetupClientInterceptor(Duration.ofSeconds(5));
    }
*/
    @Bean
    public ClientConfig clientConfig(@Value("${hazelcast.cluster.name}") String cluster, 
    								 @Value("${hazelcast.server.addresses}") String[] addresses) {
        ClientConfig config = new ClientConfig();
        config.setClusterName(cluster);
        config.getNetworkConfig().addAddress(addresses);
        return config;
    }

    @Bean
    public HazelcastInstance hazelcastInstance(ClientConfig clientConfig) {
        return HazelcastClient.newHazelcastClient(clientConfig);
    }
/* 
    @Bean
    public RemoteCacheManager remoteCacheManager() {
        ConfigurationBuilder builder = new ConfigurationBuilder();
        builder.addServer()
               .host(host)
               .port(port);
        return new RemoteCacheManager(builder.build());
    }

    @Bean
    public SpringRemoteCacheManager cacheManager(RemoteCacheManager remoteCacheManager) {
        return new SpringRemoteCacheManager(remoteCacheManager);
    }
 */
    @Bean
    public CacheManager cacheManager(HazelcastInstance hazelcastInstance) {
    	HazelcastCacheManager delegate = new HazelcastCacheManager(hazelcastInstance);
//        return new HazelcastCacheManager(hazelcastInstance);
        return new TransactionAwareCacheManagerProxy(delegate);
    }
    
}
