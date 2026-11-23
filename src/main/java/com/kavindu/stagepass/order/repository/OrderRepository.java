package com.kavindu.stagepass.order.repository;

import com.kavindu.stagepass.entity.Enums.OrderStatus;
import com.kavindu.stagepass.entity.Orders;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Orders, Long> {

    @EntityGraph(attributePaths = {"show", "show.event", "show.event.venue"})
    Optional<Orders> findByPublicRef(String publicRef);

    Optional<Orders> findByIdempotencyKey(String idempotencyKey);

    Optional<Orders> findByHoldId(String holdId);

    boolean existsByPublicRef(String publicRef);

    /**
     * SELECT ... FOR UPDATE: two webhook deliveries for the same order wait for each other
     * instead of both "confirming" it at the same time.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Orders o where o.publicRef = :ref")
    Optional<Orders> findByPublicRefForUpdate(@Param("ref") String publicRef);

    @EntityGraph(attributePaths = {"show", "show.event", "show.event.venue"})
    @Query("""
            select o from Orders o
            where o.user.id = :userId and o.status in :statuses
            order by o.createdAt desc
            """)
    List<Orders> findByUserAndStatusIn(@Param("userId") Long userId,
                                       @Param("statuses") Collection<OrderStatus> statuses);

    /** Expiry job. Uses the partial index ix_orders_pending_expiry (WHERE status = 'PENDING'). */
    @Modifying
    @Query("""
            update Orders o set o.status = com.kavindu.stagepass.entity.Enums.OrderStatus.EXPIRED
            where o.status = com.kavindu.stagepass.entity.Enums.OrderStatus.PENDING
              and o.holdExpiresAt < :cutoff
            """)
    int expirePendingBefore(@Param("cutoff") Instant cutoff);
}
