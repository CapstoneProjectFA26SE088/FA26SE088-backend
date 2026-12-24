package com.fa26se088.filmlink.client.payment;

/**
 * Kết quả truy vấn trạng thái giao dịch VNPay QueryDR (UH-19, BE2-14).
 *
 * @param signatureValid chữ ký {@code vnp_SecureHash} trong phản hồi có hợp lệ hay không
 * @param responseCode mã phản hồi API QueryDR ({@code vnp_ResponseCode}, "00" là gọi API thành công)
 * @param transactionStatus trạng thái giao dịch ({@code vnp_TransactionStatus}, "00" là đã thanh toán)
 * @param transactionNo mã giao dịch phía VNPay ({@code vnp_TransactionNo})
 * @param amountVnd số tiền VND đã chia 100 (có thể {@code null})
 * @param bankCode mã ngân hàng ({@code vnp_BankCode})
 * @param maskedRawPayload payload phản hồi đã ẩn {@code vnp_SecureHash} để lưu {@code payment_gateway_events}
 */
public record VnPayQueryDrResponse(
    boolean signatureValid,
    String responseCode,
    String transactionStatus,
    String transactionNo,
    Long amountVnd,
    String bankCode,
    String maskedRawPayload) {}
