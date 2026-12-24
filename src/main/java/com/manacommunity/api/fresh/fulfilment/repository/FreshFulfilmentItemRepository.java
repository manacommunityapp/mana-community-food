package com.manacommunity.api.fresh.fulfilment.repository;

import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface FreshFulfilmentItemRepository extends JpaRepository<FreshFulfilmentItem, Long> {

    List<FreshFulfilmentItem> findByFulfilmentGroupId(Long fulfilmentGroupId);

    List<FreshFulfilmentItem> findByOrderItemId(Long orderItemId);

    List<FreshFulfilmentItem> findByBatchId(Long batchId);

    /** Items of a product that may come from a bad batch: ordered in the window and not delivered before it was made. */
    @Query("select i from FreshFulfilmentItem i join fetch i.fulfilmentGroup g join fetch g.order "
            + "where i.vendorProduct.id = :productId and (:anyBatch = true or i.batch is null) "
            + "and i.createdAt >= :orderedFrom and i.createdAt <= :orderedTo "
            + "and g.status <> com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus.CANCELLED "
            + "and (g.deliveredAt is null or g.deliveredAt >= :producedAt)")
    List<FreshFulfilmentItem> findPossiblyAffected(@Param("productId") Long productId, @Param("anyBatch") boolean anyBatch,
                                                  @Param("orderedFrom") Instant orderedFrom, @Param("orderedTo") Instant orderedTo,
                                                  @Param("producedAt") Instant producedAt);
}
