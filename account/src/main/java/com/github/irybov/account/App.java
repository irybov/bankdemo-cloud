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
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
//import org.springframework.validation.beanvalidation.OptionalValidatorFactoryBean;
import org.springframework.web.client.RestTemplate;

import com.hazelcast.client.HazelcastClient;
import com.hazelcast.client.config.ClientConfig;
import com.hazelcast.core.HazelcastInstance;
//import com.hazelcast.spring.boot.HazelcastBoot4ObjectExtractionAutoConfiguration;
import com.hazelcast.spring.cache.HazelcastCacheManager;

@SpringBootApplication
//@SpringBootApplication(exclude = HazelcastBoot4ObjectExtractionAutoConfiguration.class)
@EnableDiscoveryClient
@EnableFeignClients
@EnableCaching(order = 0)
@EnableTransactionManagement(order = 1)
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
