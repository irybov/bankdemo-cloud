package com.github.irybov.account;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.github.irybov.shared.AccountRequest;
import com.github.irybov.shared.AccountResponse;
import com.github.irybov.shared.AccountServiceGrpc;
import com.github.irybov.shared.BillSyncRequest;
import com.google.protobuf.Empty;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AccountGrpcService extends AccountServiceGrpc.AccountServiceImplBase {

    private final AccountService accountService;

    @Override
    @Transactional(readOnly = true, noRollbackFor = Exception.class)
    public void getAccountInfo(AccountRequest request, StreamObserver<AccountResponse> responseObserver) {
    	
        try {
            Account account = accountService.getAccount(request.getPhone());

            AccountResponse response = AccountResponse.newBuilder()
                    .setId(account.getId())
                    .build();

            responseObserver.onNext(response);
            responseObserver.onCompleted();

        }
        catch (ResponseStatusException ex) {
            Status grpcStatus = (ex.getStatusCode() == HttpStatus.NOT_FOUND)
                    ? Status.NOT_FOUND
                    : Status.INVALID_ARGUMENT;

            responseObserver.onError(
                grpcStatus
                    .withDescription(ex.getReason())
                    .asRuntimeException()
            );
        }
        catch (Exception ex) {
            responseObserver.onError(
                Status.INTERNAL
                    .withDescription("Internal error while fetching account")
                    .withCause(ex)
                    .asRuntimeException()
            );
        }
    }
    
    @Override
    public void onBillCreated(BillSyncRequest request, StreamObserver<Empty> responseObserver) {
        accountService.onBillCreated(request.getOwner(), request.getBillId());
        responseObserver.onNext(Empty.getDefaultInstance());
        responseObserver.onCompleted();
    }
    @Override
    public void onBillDeleted(BillSyncRequest request, StreamObserver<Empty> responseObserver) {
        accountService.onBillDeleted(request.getOwner(), request.getBillId());
        responseObserver.onNext(Empty.getDefaultInstance());
        responseObserver.onCompleted();
    }
    
}
