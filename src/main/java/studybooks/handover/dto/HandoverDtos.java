package studybooks.handover.dto;

import jakarta.validation.constraints.NotBlank;

public final class HandoverDtos {

    private HandoverDtos() {}

    public record RecordPaymentRequest(@NotBlank String method) {}

    public record PaymentView(Long id, String method, long amountVnd, String status) {}
}
