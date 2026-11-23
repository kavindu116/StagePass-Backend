package com.kavindu.stagepass.payment.repository;

import com.kavindu.stagepass.entity.Enums.PaymentProvider;
import com.kavindu.stagepass.entity.Payments;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payments, Long> {

    Optional<Payments> findByProviderAndProviderPaymentId(PaymentProvider provider, String providerPaymentId);

    List<Payments> findByOrderId(Long orderId);
}
