package com.github.irybov.bill;

import java.util.HashSet;
import java.util.Set;

import com.github.irybov.shared.BillDTO;
import com.hazelcast.core.EntryEvent;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.hazelcast.map.listener.EntryAddedListener;
import com.hazelcast.map.listener.EntryRemovedListener;
import com.hazelcast.map.listener.EntryUpdatedListener;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;

//@Component
@RequiredArgsConstructor
public class BillCacheSyncListener implements 
	EntryAddedListener<Integer, Bill>,
	EntryUpdatedListener<Integer, Bill>,
	EntryRemovedListener<Integer, Bill> {
	
	private final HazelcastInstance hazelcast;
	private final BillMapper mapStruct;
	
	private static final String BILLS = "bills";
	private static final String DTOS = "dtos";
	private static final String SETS = "sets";
	
	@PostConstruct
	public void register() {
		IMap<Integer, Bill> billsMap = hazelcast.getMap(BILLS);
			// true = include the Bill value in the event
			billsMap.addEntryListener(this, true);
	}
	
	@Override
	public void entryAdded(EntryEvent<Integer, Bill> event) {
		syncUpsert(event.getValue());
	}
	
	@Override
	public void entryUpdated(EntryEvent<Integer, Bill> event) {
		syncUpsert(event.getValue());
	}
	
	@Override
	public void entryRemoved(EntryEvent<Integer, Bill> event) {
		Bill oldBill = event.getOldValue();
		if (oldBill == null) return;
		
		IMap<Integer, BillDTO> dtosMap = hazelcast.getMap(DTOS);
		IMap<Integer, Set<BillDTO>> listMap = hazelcast.getMap(SETS);
		
		dtosMap.remove(oldBill.getId());
		
		listMap.computeIfPresent(oldBill.getOwner(), (owner, list) -> {
		    Set<BillDTO> updated = new HashSet<>(list);
		    updated.removeIf(dto -> dto.getId() == oldBill.getId());
		    return updated.isEmpty() ? null : updated; // Returning null evicts the empty list!
		});
	}
		
	private void syncUpsert(Bill bill) {
		BillDTO dto = mapStruct.toDTO(bill);
		IMap<Integer, BillDTO> dtosMap = hazelcast.getMap(DTOS);
		IMap<Integer, Set<BillDTO>> listMap = hazelcast.getMap(SETS);
		
		dtosMap.put(bill.getId(), dto);
		
		listMap.computeIfPresent(bill.getOwner(), (owner, list) -> {
		    Set<BillDTO> updated = new HashSet<>(list);
		    updated.removeIf(item -> item.getId() == dto.getId());
		    updated.add(dto);
		    return updated;
		});
	}
}
