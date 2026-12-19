package studybooks.handover.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import studybooks.handover.entity.Payment;
import studybooks.order.entity.Order;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findByOrder(Order order);
}
