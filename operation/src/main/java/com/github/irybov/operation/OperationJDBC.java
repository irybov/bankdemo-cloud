package com.github.irybov.operation;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.PagingAndSortingRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface OperationJDBC extends PagingAndSortingRepository<Operation, Long>, CrudRepository<Operation, Long> {
	
	Slice<Operation> findBySenderOrRecipientOrderByIdDesc(int sender, int recipient, Pageable pageable);
}
