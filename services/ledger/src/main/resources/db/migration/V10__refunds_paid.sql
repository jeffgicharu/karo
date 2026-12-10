-- A refund the school has paid. Karo never moves money: the school reverses the M-Pesa payment or pays the
-- money back from its bank, and the bursar records it here with the reference, which closes the payment.
alter table payment drop constraint payment_status_check;
alter table payment add constraint payment_status_check
    check (status in ('MATCHED', 'PARTIALLY_ALLOCATED', 'UNMATCHED', 'UNROUTED', 'REFUND_REQUESTED', 'REFUNDED'));

alter table payment add column refunded_minor bigint not null default 0 check (refunded_minor >= 0);
alter table payment add column refunded_on date;
alter table payment add column refund_reference text;

alter table payment_decision drop constraint payment_decision_action_check;
alter table payment_decision add constraint payment_decision_action_check
    check (action in ('REFUND_REQUESTED', 'REFUND_PAID', 'ALLOCATION_REVERSED', 'SUGGESTION_DISMISSED'));

alter table journal_entry drop constraint journal_entry_entry_type_check;
alter table journal_entry add constraint journal_entry_entry_type_check
    check (entry_type in ('RECEIPT', 'ALLOCATION', 'INVOICE', 'CREDIT', 'REVERSAL', 'REFUND'));
