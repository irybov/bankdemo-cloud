package com.github.irybov.account;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.github.irybov.shared.AccountRequest;
import com.github.irybov.shared.AccountResponse;
import com.github.irybov.shared.AccountServiceGrpc;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountGrpcServiceTest {

    @Mock
    private AccountService accountService;

    private Server server;
    private ManagedChannel channel;
    private AccountServiceGrpc.AccountServiceBlockingStub blockingStub;

    @BeforeEach
    void setUp() throws Exception {
        String serverName = InProcessServerBuilder.generateName();

        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(new AccountGrpcService(accountService))
                .build()
                .start();

        channel = InProcessChannelBuilder.forName(serverName)
                .directExecutor()
                .build();

        blockingStub = AccountServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void tearDown() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void getAccountInfo_ViaStub_ReturnsResponse() {
        Account mockAccount = new Account();
        mockAccount.setId(42);
        when(accountService.getAccount("+123")).thenReturn(mockAccount);

        AccountResponse response = blockingStub.getAccountInfo(
                AccountRequest.newBuilder().setPhone("+123").build()
        );

        assertEquals(42L, response.getId());
    }

    @Test
    void getAccountInfo_ViaStub_ThrowsStatusRuntimeException() {
        when(accountService.getAccount("+123")).thenThrow(new RuntimeException("Fail"));

        StatusRuntimeException ex = assertThrows(StatusRuntimeException.class, () ->
                blockingStub.getAccountInfo(AccountRequest.newBuilder().setPhone("+123").build())
        );

        assertEquals(Status.Code.INTERNAL, ex.getStatus().getCode());
    }
}
