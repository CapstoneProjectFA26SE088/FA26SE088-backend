package com.fa26se088.filmlink.dto.payment.response;

/** Thông tin tài khoản ngân hàng hiện hành của đối tác/khách hàng để Admin chuyển khoản hoàn tiền thủ công. */
public record RecipientBankSnapshotResponse(
    String bankName, String bankAccountNumber, String accountHolderName) {}
