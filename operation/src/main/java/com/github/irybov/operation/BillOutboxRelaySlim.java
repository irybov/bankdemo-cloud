package com.github.irybov.operation;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.Semaphore;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.client.HttpClientErrorException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@ConditionalOnProperty(name = "slim.mode.enabled", havingValue = "true")
@RequiredArgsConstructor
public class BillOutboxRelaySlim {

    private static final TypeReference<Map<Integer, Double>> MAP_TYPE = new TypeReference<>() {};

    private final OperationOutboxRepo outboxRepository;
    private final BillClient billClient;
    private final ObjectMapper objectMapper;
    private final TransactionOperations txOps;

    private final Semaphore lock = new Semaphore(1);
    
    @Scheduled(fixedRate = 1000)
    public void relayPendingBills() {
    	
        if (!lock.tryAcquire()) return; // Skip this tick if the previous batch is still processing
    	
        try {
	        List<OperationOutbox> batch = txOps.execute(status -> {
	            Instant now = Instant.now();
	            List<OperationOutbox> claimed = outboxRepository.claimBatch(now, 20);
	            claimed.forEach(item -> item.setNextAttemptAt(now.plusSeconds(120)));
	            return outboxRepository.saveAll(claimed);
	        });
	
	        if (batch == null || batch.isEmpty()) return;
	
	        for (OperationOutbox item : batch) {
	            try {
	            	Map<Integer, Double> payload = objectMapper.readValue(item.getPayload(), MAP_TYPE);
	                billClient.updateBalance(item.getId(), payload);
	                item.markSent();
	            }
	            catch (NoSuchElementException | HttpClientErrorException.BadRequest | 
	            	   HttpClientErrorException.NotFound | HttpClientErrorException.UnprocessableContent ex) {
	                item.markFailed(ex);
	            }
	            catch (Exception ex) {item.scheduleRetry(ex);}
	            outboxRepository.save(item);
	        }
	    }
        finally {lock.release();} // <-- Unlocks here; the next 1s fixedRate tick picks up the next batch
    }

    @Scheduled(cron = "0 0 3 * * *")
    public void cleanupSentBills() {
        txOps.executeWithoutResult(status ->
            outboxRepository.deleteSentOlderThan(Instant.now().minus(7, ChronoUnit.DAYS), 0)
        );
    }
    
}
