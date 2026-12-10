package com.jeffgicharu.karo.notify.messages;

import com.jeffgicharu.karo.events.AllocationReversed;
import com.jeffgicharu.karo.events.FeeReminderRequested;
import com.jeffgicharu.karo.events.PaymentAllocated;
import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.messaging.InboundEvent;
import com.jeffgicharu.karo.messaging.MalformedEventException;
import com.jeffgicharu.karo.messaging.ProcessedEvents;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Queues messages for changes to students' accounts. Queuing and marking the event handled happen in one
 * transaction, so a re-delivered event queues nothing twice. Sending is the dispatcher's job.
 */
@Component
class AccountEventsListener {

    static final String CONSUMER = "notify-student-accounts";
    private static final Logger log = LoggerFactory.getLogger(AccountEventsListener.class);

    private final MessageComposer composer;
    private final OutgoingMessages messages;
    private final QuietHours quietHours;
    private final ProcessedEvents processed;
    private final TransactionTemplate transactions;
    private final JsonMapper json;
    private final Clock clock;
    private final MeterRegistry meters;

    AccountEventsListener(
            MessageComposer composer,
            OutgoingMessages messages,
            QuietHours quietHours,
            ProcessedEvents processed,
            TransactionTemplate transactions,
            JsonMapper json,
            Clock clock,
            MeterRegistry meters) {
        this.composer = composer;
        this.messages = messages;
        this.quietHours = quietHours;
        this.processed = processed;
        this.transactions = transactions;
        this.json = json;
        this.clock = clock;
        this.meters = meters;
    }

    @KafkaListener(id = "notify-student-accounts", topics = Topics.STUDENT_ACCOUNTS, groupId = "notify")
    void onAccountEvent(ConsumerRecord<String, String> record) {
        InboundEvent event = InboundEvent.from(record);
        List<MessageComposer.Outgoing> outgoing = switch (event.type()) {
            case PaymentAllocated.TYPE ->
                composer.receipt(read(event, PaymentAllocated.VERSION, PaymentAllocated.class));
            case AllocationReversed.TYPE ->
                composer.reversal(read(event, AllocationReversed.VERSION, AllocationReversed.class));
            case FeeReminderRequested.TYPE ->
                composer.reminder(read(event, FeeReminderRequested.VERSION, FeeReminderRequested.class));
            default -> {
                log.warn("Ignoring unexpected {} event {} on {}", event.type(), event.id(), record.topic());
                yield List.of();
            }
        };
        transactions.executeWithoutResult(status -> {
            if (!processed.claim(CONSUMER, event.id())) {
                return;
            }
            for (var message : outgoing) {
                if (messages.enqueue(message, quietHours.earliest(message.kind(), clock.instant()))) {
                    meters.counter("karo.notify.queued", "kind", message.kind().name())
                            .increment();
                }
            }
        });
    }

    private <T> T read(InboundEvent event, int version, Class<T> shape) {
        if (event.version() != version) {
            throw new MalformedEventException("Unsupported " + event.type() + " version " + event.version(), null);
        }
        try {
            return json.readValue(event.payload(), shape);
        } catch (JacksonException e) {
            throw new MalformedEventException(event.type() + " payload does not parse", e);
        }
    }
}
