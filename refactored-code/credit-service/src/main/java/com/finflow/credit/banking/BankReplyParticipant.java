package com.finflow.credit.banking;

/** A saga participant that finalises its own aggregate when core-banking replies. Runs in the consumer transaction. */
public interface BankReplyParticipant {

    BankRequest.ReferenceType referenceType();

    void onBankReply(BankRequest request, boolean success, String failureReason);
}
