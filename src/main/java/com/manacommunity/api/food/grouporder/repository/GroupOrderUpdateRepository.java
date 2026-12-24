package com.manacommunity.api.food.grouporder.repository;

import com.manacommunity.api.food.grouporder.entity.GroupOrderUpdate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GroupOrderUpdateRepository extends JpaRepository<GroupOrderUpdate, Long> {

    List<GroupOrderUpdate> findByGroupOrderIdOrderByPostedAtAsc(Long groupOrderId);
}
