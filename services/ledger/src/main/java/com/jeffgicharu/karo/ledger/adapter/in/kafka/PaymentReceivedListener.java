package com.jeffgicharu.karo.ledger.adapter.in.kafka;

import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.ledger.application.PaymentReception;
import com.jeffgicharu.karo.messaging.InboundEvent;
import com.jeffgicharu.karo.messaging.MalformedEventException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
class PaymentReceivedListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentReceivedListener.class);

    private final PaymentReception reception;
    private final JsonMapper json;

    PaymentReceivedListener(PaymentReception reception, JsonMapper json) {
        this.reception = reception;
        this.json = json;
    }

    @KafkaListener(id = "ledger-payments-received", topics = Topics.PAYMENTS_RECEIVED, groupId = "ledger")
    void onPaymentReceived(ConsumerRecord<String, String> record) {
        InboundEvent event = InboundEvent.from(record);
        if (!PaymentReceived.TYPE.equals(event.type())) {
            log.warn("Ignoring unexpected {} event {} on {}", event.type(), event.id(), record.topic());
            return;
        }
        if (event.version() != PaymentReceived.VERSION) {
            throw new MalformedEventException("Unsupported PaymentReceived version " + event.version(), null);
        }
        PaymentReceived payment;
        try {
            payment = json.readValue(event.payload(), PaymentReceived.class);
        } catch (JacksonException e) {
            throw new MalformedEventException("PaymentReceived payload does not parse", e);
        }
        reception.receive(event.id(), payment);
    }
}
