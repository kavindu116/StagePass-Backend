package com.kavindu.stagepass.order.controller;

import com.kavindu.stagepass.order.dto.CreateOrderRequest;
import com.kavindu.stagepass.order.dto.MyOrderResponse;
import com.kavindu.stagepass.order.dto.OrderResponse;
import com.kavindu.stagepass.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import com.kavindu.stagepass.auth.AuthUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Tag(name = "Orders", description = "Checkout: hold -> PENDING order -> (payment) -> CONFIRMED")
public class OrderController {

    private final OrderService orderService;

    @PostMapping("/orders")
    @Operation(summary = "Create a PENDING order from a seat hold. Send Idempotency-Key to make retries safe.")
    public ResponseEntity<OrderResponse> create(
            @Valid @RequestBody CreateOrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) @Size(max = 64) String idempotencyKey,
            @AuthenticationPrincipal Jwt jwt) {
        OrderResponse order = orderService.createOrder(request, idempotencyKey, AuthUser.from(jwt).id());
        return ResponseEntity.created(URI.create("/api/orders/" + order.orderRef())).body(order);
    }

    @GetMapping("/orders/{orderRef}")
    @Operation(summary = "Order status, items, totals — and tickets once CONFIRMED")
    public OrderResponse get(@PathVariable String orderRef, @AuthenticationPrincipal Jwt jwt) {
        return orderService.getOrder(orderRef, AuthUser.from(jwt));
    }

    @GetMapping("/me/orders")
    @Operation(summary = "My Tickets: the current user's confirmed orders")
    public List<MyOrderResponse> myOrders(@AuthenticationPrincipal Jwt jwt) {
        return orderService.myOrders(AuthUser.from(jwt).id());
    }
}
