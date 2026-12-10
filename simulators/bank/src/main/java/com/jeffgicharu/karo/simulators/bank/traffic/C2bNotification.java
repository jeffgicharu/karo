package com.jeffgicharu.karo.simulators.bank.traffic;

import com.fasterxml.jackson.annotation.JsonProperty;

/** A C2B confirmation in Safaricom's shape, as Daraja posts it to a registered URL. */
public record C2bNotification(
        @JsonProperty("TransactionType") String transactionType,
        @JsonProperty("TransID") String transId,
        @JsonProperty("TransTime") String transTime,
        @JsonProperty("TransAmount") String transAmount,
        @JsonProperty("BusinessShortCode") String businessShortCode,
        @JsonProperty("BillRefNumber") String billRefNumber,
        @JsonProperty("InvoiceNumber") String invoiceNumber,
        @JsonProperty("OrgAccountBalance") String orgAccountBalance,
        @JsonProperty("ThirdPartyTransID") String thirdPartyTransId,
        @JsonProperty("MSISDN") String msisdn,
        @JsonProperty("FirstName") String firstName,
        @JsonProperty("MiddleName") String middleName,
        @JsonProperty("LastName") String lastName) {}
