package com.github.irybov.operation;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;

import com.querydsl.sql.SQLQueryFactory;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@ConditionalOnProperty(name = "slim.mode.enabled", havingValue = "false", matchIfMissing = true)
@RequiredArgsConstructor
public class BillOutboxRelay {

	private final BillOutboxProperties props;
	
    private static final TypeReference<Map<Integer, Double>> MAP_TYPE = new TypeReference<>() {};
    private static final long MAX_ITEM_TIMEOUT_SEC = 5L; // Matches @Retryable(timeout = 5000)
//    private static final int PARALLEL_THRESHOLD = 100;
//    private static final Duration RETENTION = Duration.ofDays(7);
//    private static final int CLEAN_UP_BATCH_SIZE = 1000;

    private final JdbcTemplate jdbcTemplate;
    private final OperationOutboxRepo outboxRepository;
    private final BillClient billClient;
    private final ObjectMapper objectMapper;
    private final TransactionOperations txOps;
    
    private final Semaphore lock = new Semaphore(1);

    @Scheduled(fixedRate = 1, timeUnit = TimeUnit.SECONDS)
    public void relayPendingBills() {
    	
        if (!lock.tryAcquire()) {return;} // Skip this tick if the previous batch is still processing
    	
        try {
	        List<OperationOutbox> batch = txOps.execute(status -> {
	            Instant now = Instant.now();
	            List<OperationOutbox> claimed = outboxRepository.claimBatch(now, props.batchSize());
	            if (claimed.isEmpty()) return List.of();
	            
	            boolean runSequential = claimed.size() < props.parallelThreshold();
	            long leaseSeconds = runSequential
	                    ? (claimed.size() * MAX_ITEM_TIMEOUT_SEC) + 15L
	                    : MAX_ITEM_TIMEOUT_SEC + 25L; // 30s lease when all items run concurrently
	
	            Instant leaseUntil = now.plusSeconds(leaseSeconds);
	            claimed.forEach(item -> item.setNextAttemptAt(leaseUntil));
	            batchUpdate(claimed);
	            return claimed;
	        });
        
	        if (batch == null || batch.isEmpty()) return;
	        // NO TX: Execute HTTP calls without holding any DB connection
	        if (batch.size() < props.parallelThreshold()) {
		        for (OperationOutbox item : batch) {
		        	processItem(item);
		        	outboxRepository.save(item);
		        }
	        }
	        else {
		        // NO TX: Send all HTTP calls concurrently on virtual threads
			    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			        for (OperationOutbox item : batch) executor.submit(() -> processItem(item));
			    } // Blocks virtual scheduler thread until all tasks finish, then starts 1s fixedDelay
			    // TX 2: Persist all updated statuses in a single batch save
			    txOps.executeWithoutResult(status -> batchUpdate(batch));
	        }
        }
        finally {lock.release();} // <-- Unlocks here; the next 1s fixedRate tick picks up the next batch
    }
    
    private void processItem(OperationOutbox item) {
    	
        try {
            Map<Integer, Double> payload = objectMapper.readValue(item.getPayload(), MAP_TYPE);
            billClient.updateBalance(item.getId(), payload);
//            item.setStatus(OperationOutbox.Status.SENT);
            item.markSent();
        }
        catch (HttpClientErrorException.TooManyRequests ex) {
//        	scheduleBackoff(item);
        	item.scheduleRetry(ex);
        }
        // Non-retryable 4xx business error -> mark FAILED so it doesn't poison the queue
        catch (NoSuchElementException
        		| HttpClientErrorException.BadRequest           // 400 - malformed payload
                | HttpClientErrorException.NotFound             // 404 - bill doesn't exist
                | HttpClientErrorException.MethodNotAllowed     // 405 - wrong HTTP method
                | HttpClientErrorException.Conflict             // 409 - business state conflict
                | HttpClientErrorException.UnprocessableContent // 422 - validation rule failed
                ex) {
//            item.setStatus(OperationOutbox.Status.FAILED);
            item.markFailed(ex);
        }
        catch (Exception ex) {
//        	scheduleBackoff(item);
        	item.scheduleRetry(ex);
        }
    }
    // Transient outage -> keep PENDING and back off in DB (10s, 20s, 40s... up to 5 min)
//    private void scheduleBackoff(OperationOutbox item) {
//        int nextAttempt = item.getAttempts() + 1;
//        long backoffSeconds = Math.min(300, (long) (10 * Math.pow(2, nextAttempt - 1)));
//        item.setAttempts(nextAttempt);
//        item.setNextAttemptAt(Instant.now().plusSeconds(backoffSeconds));
//    }
    private void batchUpdate(List<OperationOutbox> batch) {
        jdbcTemplate.batchUpdate(
            """
            UPDATE bankdemo.operations_outbox
            SET status = ?, attempts = ?, next_attempt_at = ?, last_error = ?
            WHERE id = ?
            """,
            batch,
            batch.size(),
            (ps, item) -> {
                ps.setString(1, item.getStatus().name());
                ps.setInt(2, item.getAttempts());
                ps.setTimestamp(3, Timestamp.from(item.getNextAttemptAt()));
                ps.setString(4, item.getLastError());
                ps.setObject(5, item.getId());
            }
        );
    }
    
    @Scheduled(cron = "${outbox.bill.cleanup-cron:0 0 3 * * *}")
    public void cleanupSentBills() {
    	
        Instant cutoff = Instant.now().minus(props.retention());
        int limit = props.cleanupBatchSize();
        int totalDeleted = 0;
        int deleted;

        do {
            Integer count = txOps.execute(status -> outboxRepository.deleteSentOlderThan(cutoff, limit));
            deleted = (count != null) ? count : 0;
            totalDeleted += deleted;
        }
        while (deleted == limit);

        if (totalDeleted > 0) {
            log.info("Cleaned up {} SENT outbox records older than {}", totalDeleted, cutoff);
        }
    }
    
}
