package com.kavindu.stagepass.ticket.service;

import com.kavindu.stagepass.common.exception.BusinessRuleException;
import com.kavindu.stagepass.common.exception.InvalidSignatureException;
import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import com.kavindu.stagepass.common.exception.TicketAlreadyUsedException;
import com.kavindu.stagepass.entity.Enums.OrderStatus;
import com.kavindu.stagepass.entity.Enums.TicketStatus;
import com.kavindu.stagepass.entity.OrderItems;
import com.kavindu.stagepass.entity.Shows;
import com.kavindu.stagepass.entity.Tickets;
import com.kavindu.stagepass.ticket.dto.CheckInRequest;
import com.kavindu.stagepass.ticket.dto.CheckInResponse;
import com.kavindu.stagepass.ticket.token.TicketClaims;
import com.kavindu.stagepass.ticket.token.TicketTokenService;
import com.kavindu.stagepass.order.repository.TicketRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Gate check-in. Two layers:
 *  1. the QR signature  -> forged / edited / expired codes are rejected without trusting anything in them
 *  2. a row lock in Postgres -> the same genuine ticket is admitted once, even if two gates scan it together
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CheckInService {

    private final TicketTokenService tokens;
    private final TicketRepository ticketRepository;

    @Transactional
    public CheckInResponse checkIn(CheckInRequest request) {
        TicketClaims claims = tokens.verify(request.token());

        if (request.showId() != null && !request.showId().equals(claims.showId())) {
            throw new BusinessRuleException("This ticket is for a different show");
        }

        Tickets ticket = ticketRepository.lockByCode(claims.code())          // SELECT ... FOR UPDATE
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", claims.code().toString()));
        if (!ticket.getId().equals(claims.ticketId())) {
            // Valid signature but the ids don't line up: only possible if the signing key leaked
            log.error("Ticket {} QR claims id {} - possible signing key compromise", ticket.getId(), claims.ticketId());
            throw new InvalidSignatureException("This QR code is not a valid Stagepass ticket");
        }
        if (ticket.getOrder().getStatus() != OrderStatus.CONFIRMED) {
            throw new BusinessRuleException("This booking is " + ticket.getOrder().getStatus());
        }

        switch (ticket.getStatus()) {
            case USED -> throw new TicketAlreadyUsedException(claims.seat(), ticket.getCheckedInAt());
            case CANCELLED -> throw new BusinessRuleException("This ticket was cancelled");
            case VALID -> {
                ticket.setStatus(TicketStatus.USED);
                ticket.setCheckedInAt(Instant.now());                    // DB check: USED <=> checked_in_at set
                // TODO Phase 5: ticket.setCheckedInBy(currentStaffUser)
            }
        }

        OrderItems item = ticket.getOrderItem();
        Shows show = ticket.getShowSeat().getShow();
        log.info("Checked in ticket {} seat {} (order {})", ticket.getCode(), claims.seat(), ticket.getOrder().getPublicRef());
        return new CheckInResponse("ADMITTED", ticket.getCode(), ticket.getOrder().getPublicRef(),
                show.getEvent().getTitle(), show.getLabel(), claims.seat(), item.getTier().getName(),
                item.getAttendeeName() != null ? item.getAttendeeName() : ticket.getOrder().getContactName(),
                ticket.getCheckedInAt());
    }
}
