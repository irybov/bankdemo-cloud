package com.github.irybov.account;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.repository.ListCrudRepository;
import org.springframework.data.repository.query.QueryByExampleExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface AccountJDBC extends ListCrudRepository<Account, Integer> {

	Account findByPhone(String phone);
	
    Slice<Account> findBySurnameStartingWithIgnoreCase(String surname, Pageable pageable);

    Slice<Account> findBySurnameStartingWithIgnoreCaseAndIsActive(String surname, boolean isActive, Pageable pageable);
}
