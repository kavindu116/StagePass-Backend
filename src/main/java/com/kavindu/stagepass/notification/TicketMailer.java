package com.kavindu.stagepass.notification;

import com.kavindu.stagepass.common.exception.BusinessRuleException;
import com.kavindu.stagepass.ticket.dto.TicketBundle;
import com.kavindu.stagepass.ticket.render.TicketPdfRenderer;
import com.kavindu.stagepass.ticket.service.TicketBundleService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

/** Builds the tickets PDF and emails it. A MailException bubbles up so Kafka retries the event. */
@Slf4j
@Service
public class TicketMailer {

    private final TicketBundleService bundles;
    private final TicketPdfRenderer pdfRenderer;
    private final JavaMailSender mailSender;
    private final String from;
    private final String frontendUrl;

    public TicketMailer(TicketBundleService bundles, TicketPdfRenderer pdfRenderer, JavaMailSender mailSender,
                        @Value("${app.mail.from}") String from,
                        @Value("${app.payhere.frontend-url:http://localhost:3000}") String frontendUrl) {
        this.bundles = bundles;
        this.pdfRenderer = pdfRenderer;
        this.mailSender = mailSender;
        this.from = from;
        this.frontendUrl = frontendUrl.replaceAll("/$", "");
    }

    /** @return false if there was nothing to send (order not confirmed any more) */
    public boolean sendTickets(String orderRef) {
        TicketBundle bundle;
        try {
            bundle = bundles.forOrder(orderRef);
        } catch (BusinessRuleException e) {
            log.warn("Not emailing tickets for {}: {}", orderRef, e.getMessage());
            return false;
        }
        byte[] pdf = pdfRenderer.render(bundle);
        String bookingUrl = frontendUrl + "/booking/" + bundle.orderRef();

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper mail = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            mail.setFrom(from);
            mail.setTo(bundle.contactEmail());
            mail.setSubject(TicketEmailComposer.subject(bundle));
            mail.setText(TicketEmailComposer.plainText(bundle, bookingUrl), TicketEmailComposer.html(bundle, bookingUrl));
            mail.addAttachment("stagepass-" + bundle.orderRef() + ".pdf", new ByteArrayResource(pdf), "application/pdf");
            mailSender.send(message);
        } catch (MessagingException e) {
            throw new IllegalStateException("Could not build the ticket email for " + orderRef, e);
        }
        log.info("Emailed {} ticket(s) for order {} to {}", bundle.tickets().size(), orderRef, mask(bundle.contactEmail()));
        return true;
    }

    /** k*****@gmail.com — keep personal data out of logs */
    static String mask(String email) {
        if (email == null) return null;
        int at = email.indexOf('@');
        return at <= 1 ? "***" + email.substring(Math.max(at, 0)) : email.charAt(0) + "*****" + email.substring(at);
    }
}
