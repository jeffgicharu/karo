package com.jeffgicharu.karo.intake.adapter.in.mpesa;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Daraja's expected reply. A result code of "0" accepts the transaction. */
record C2bResponse(
        @JsonProperty("ResultCode") String resultCode,
        @JsonProperty("ResultDesc") String resultDesc) {

    static C2bResponse accepted() {
        return new C2bResponse("0", "Accepted");
    }
}
