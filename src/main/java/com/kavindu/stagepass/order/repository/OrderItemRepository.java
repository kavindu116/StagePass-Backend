package com.kavindu.stagepass.order.repository;

import com.kavindu.stagepass.entity.OrderItems;
import io.lettuce.core.dynamic.annotation.Param;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface OrderItemRepository extends JpaRepository<OrderItems,Long> {
    @Query("""
            select oi from OrderItems oi
            join fetch oi.showSeat ss
            join fetch ss.venueSeat vs
            join fetch oi.tier
            where oi.order.id in :orderIds
            order by vs.posY, vs.posX
            """)
    List<OrderItems> findAllByOrderIdIn(@Param("orderIds") Collection<Long> orderIds);

    /** Just the seat ids (no entities loaded) — so the seats can be locked BEFORE they are read. */
    @Query("select oi.showSeat.id from OrderItems oi where oi.order.id = :orderId order by oi.showSeat.id")
    List<Long> findSeatIdsByOrderId(@Param("orderId") Long orderId);


}
