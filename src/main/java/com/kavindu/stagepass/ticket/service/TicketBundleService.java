package com.kavindu.stagepass.ticket.service;

import com.kavindu.stagepass.common.exception.BusinessRuleException;
import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import com.kavindu.stagepass.entity.Enums.OrderStatus;
import com.kavindu.stagepass.entity.Event;
import com.kavindu.stagepass.entity.OrderItems;
import com.kavindu.stagepass.entity.Orders;
import com.kavindu.stagepass.entity.Shows;
import com.kavindu.stagepass.entity.Tickets;
import com.kavindu.stagepass.entity.VenueSeats;
import com.kavindu.stagepass.order.repository.OrderRepository;
import com.kavindu.stagepass.order.repository.TicketRepository;
import com.kavindu.stagepass.ticket.dto.TicketBundle;
import com.kavindu.stagepass.ticket.dto.TicketView;
import com.kavindu.stagepass.ticket.token.TicketClaims;
import com.kavindu.stagepass.ticket.token.TicketTokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Loads an order's tickets (in 2 queries) and signs a QR token for each. Used by the PDF, the email and the website. */
@Service
@RequiredArgsConstructor
public class TicketBundleService {

    private final OrderRepository orderRepository;
    private final TicketRepository ticketRepository;
    private final TicketTokenService tokens;

    @Transactional(readOnly = true)
    public TicketBundle forOrder(String orderRef) {
        Orders order = orderRepository.findByPublicRef(orderRef)          // + show, event, venue
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderRef));
        if (order.getStatus() != OrderStatus.CONFIRMED) {
            throw new BusinessRuleException("Tickets are issued once the order is confirmed (it is " + order.getStatus() + ")");
        }
        Shows show = order.getShow();
        Event event = show.getEvent();

        List<TicketView> views = ticketRepository.findByOrderId(order.getId()).stream()   // + item, tier, seat
                .map(t -> toView(t, show))
                .toList();

        return new TicketBundle(order.getPublicRef(), event.getTitle(), event.getTintColor(), show.getLabel(),
                show.getStartsAt(), show.getDoorsOpenAt(), event.getVenue().getName(), event.getVenue().getAddress(),
                event.getVenue().getCity(), order.getContactName(), order.getContactEmail(), order.getTotal(),
                order.getCurrency(), views);
    }

    /** The signed token for one ticket (for GET /api/tickets/{code}/qr.png). */
    @Transactional(readOnly = true)
    public String tokenFor(UUID code) {
        Tickets ticket = ticketRepository.findWithSeatByCode(code)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", code.toString()));
        return sign(ticket, ticket.getShowSeat().getShow());
    }

    private TicketView toView(Tickets t, Shows show) {
        VenueSeats seat = t.getShowSeat().getVenueSeat();
        OrderItems item = t.getOrderItem();
        return new TicketView(t.getCode(), seatLabel(seat), seat.getSection(), item.getTier().getName(),
                item.getTier().getColor(), item.getAttendeeName(), item.getPrice(), t.getStatus(), sign(t, show));
    }

    private String sign(Tickets t, Shows show) {
        return tokens.issue(new TicketClaims(t.getId(), t.getCode(), show.getId(),
                seatLabel(t.getShowSeat().getVenueSeat())), validUntil(show));
    }

    /** A ticket QR stops working the day after the show ends. */
    static Instant validUntil(Shows show) {
        Instant end = show.getEndsAt() != null ? show.getEndsAt() : show.getStartsAt().plus(Duration.ofHours(6));
        return end.plus(Duration.ofDays(1));
    }

    static String seatLabel(VenueSeats seat) {
        return seat.getRowLabel() + seat.getSeatNumber();
    }
}
