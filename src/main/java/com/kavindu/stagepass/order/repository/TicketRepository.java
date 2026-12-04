package com.kavindu.stagepass.order.repository;

import com.kavindu.stagepass.entity.Tickets;
import com.kavindu.stagepass.order.dto.OrderResponse;
import io.lettuce.core.dynamic.annotation.Param;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TicketRepository extends JpaRepository<Tickets, Long> {
    @Query("""
            select t from Tickets t
            join fetch t.orderItem oi
            join fetch oi.tier
            join fetch t.showSeat ss
            join fetch ss.venueSeat vs
            where t.order.id = :orderId
            order by vs.posY, vs.posX
            """)
    List<Tickets> findByOrderId(@Param("orderId") Long orderId);

    long countByOrderId(Long orderId);

    /** For the QR image: the ticket plus the seat and show it is for. */
    @Query("""
            select t from Tickets t
            join fetch t.showSeat ss
            join fetch ss.venueSeat
            join fetch ss.show sh
            where t.code = :code
            """)
    Optional<Tickets> findWithSeatByCode(@Param("code") UUID code);

    /**
     * Check-in: SELECT ... FOR UPDATE on the ticket row only (no joins, so nothing else gets locked).
     * Two gates scanning the same ticket at once are serialized here -> exactly one "ADMITTED".
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Tickets t where t.code = :code")
    Optional<Tickets> lockByCode(@Param("code") UUID code);
}
