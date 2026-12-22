package studybooks.handover.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import studybooks.handover.entity.Handover;
import studybooks.order.entity.Order;

public interface HandoverRepository extends JpaRepository<Handover, Long> {

    Optional<Handover> findByOrder(Order order);

    List<Handover> findByOrder_IdIn(Collection<Long> orderIds);
}
