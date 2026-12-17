package com.github.irybov.account;

import jakarta.validation.Validator;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jdbc.repository.config.EnableJdbcAuditing;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
//import org.springframework.validation.beanvalidation.OptionalValidatorFactoryBean;
import org.springframework.web.client.RestTemplate;

import com.hazelcast.client.HazelcastClient;
import com.hazelcast.client.config.ClientConfig;
import com.hazelcast.config.EvictionConfig;
import com.hazelcast.config.EvictionPolicy;
import com.hazelcast.config.InMemoryFormat;
import com.hazelcast.config.MaxSizePolicy;
import com.hazelcast.config.NearCacheConfig;
import com.hazelcast.core.HazelcastInstance;
//import com.hazelcast.spring.boot.HazelcastBoot4ObjectExtractionAutoConfiguration;
import com.hazelcast.spring.cache.HazelcastCacheManager;

@SpringBootApplication
//@SpringBootApplication(exclude = HazelcastBoot4ObjectExtractionAutoConfiguration.class)
@EnableDiscoveryClient
@EnableFeignClients
@EnableResilientMethods(order = -1)
@EnableCaching(order = 0)
@EnableTransactionManagement(order = 1)
//@EnableJdbcAuditing
public class App 
{
    public static void main( String[] args )
    {
    	SpringApplication.run(App.class, args);
    }
//    @Value("${hazelcast.cluster.name}") String cluster;
//    @Value("${hazelcast.server.addresses}") String[] addresses;
/*    
	@Bean
	@LoadBalanced
	public RestTemplate restTemplate() {
		return new RestTemplate();
	}
*/	
	@Bean
	public Validator localValidatorFactoryBean() {
	    LocalValidatorFactoryBean bean = new LocalValidatorFactoryBean();	    
 		bean.setProviderClass(org.apache.bval.jsr.ApacheValidationProvider.class);
// 		bean.setProviderClass(org.hibernate.validator.HibernateValidator.class);	   
	    return bean;
	}

	@Bean
    public ClientConfig clientConfig(@Value("${hazelcast.cluster.name}") String cluster, 
			 						 @Value("${hazelcast.server.addresses}") String[] addresses) {
        ClientConfig config = new ClientConfig();
        config.setClusterName(cluster);
        config.getNetworkConfig().addAddress(addresses);
        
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

    @Bean
    public HazelcastInstance hazelcastInstance(ClientConfig clientConfig) {
        return HazelcastClient.newHazelcastClient(clientConfig);
    }
	
    @Bean
    public CacheManager cacheManager(HazelcastInstance hazelcastInstance) {
    	HazelcastCacheManager delegate = new HazelcastCacheManager(hazelcastInstance);
//        return new HazelcastCacheManager(hazelcastInstance);
        return new TransactionAwareCacheManagerProxy(delegate);
    }
}
