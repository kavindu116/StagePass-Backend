package com.kavindu.stagepass.order.repository;

import com.kavindu.stagepass.entity.Tickets;
import com.kavindu.stagepass.order.dto.OrderResponse;
import io.lettuce.core.dynamic.annotation.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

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
}
