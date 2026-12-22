package studybooks.order.dto;

import jakarta.validation.constraints.NotNull;
import studybooks.order.PaymentMethod;

public final class OrderDtos {

    private OrderDtos() {}

    public record CreateOrderRequest(@NotNull Long listingId, PaymentMethod paymentMethod,
                                     Long offeredListingId, Long topUpVnd) {}

    public record AcceptOrderRequest(String handoverPoint) {}

    public record ReasonRequest(String reason) {}

    public record OrderView(Long id, Long listingId, String bookTitle, String listingType,
                            long priceVnd, long topUpVnd, String paymentMethod, String status,
                            String buyerName, String sellerName, String expiresAt, String createdAt,
                            boolean buyerHandoverConfirmed, boolean sellerHandoverConfirmed,
                            boolean proposal, Long buyerId, Long sellerId) {}
}
