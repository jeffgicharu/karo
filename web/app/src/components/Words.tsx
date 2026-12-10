/**
 * Text with its codes kept whole: admission numbers (MA-2023-0157), documents (INV-000003), amounts
 * (KES 18,500), M-Pesa and phone numbers never break across lines, even mid-sentence on a phone.
 */
const UNBREAKABLE = /(\b[A-Z]{2,4}-\d{3,}(?:-\d+)*\b|KES [\d,]+(?:\.\d{2})?|M-Pesa|\+254 \d{3} \d{3} \d{3})/;

/** What the payer typed as the account; for a bank deposit, the cashier's narrative, marked as such. */
export function TypedAccount({ payment }: { payment: { accountReference: string | null; narrative: string | null } }) {
  if (payment.accountReference) return <Words text={payment.accountReference} />;
  if (payment.narrative)
    return (
      <>
        <Words text={payment.narrative} /> <span className="muted">(bank narrative)</span>
      </>
    );
  return <span className="muted">Nothing typed</span>;
}

export function Words({ text }: { text: string }) {
  const parts = text.split(UNBREAKABLE);
  return (
    <>
      {parts.map((part, i) =>
        i % 2 === 1 ? (
          <span key={i} className="nowrap">
            {part}
          </span>
        ) : (
          part
        ),
      )}
    </>
  );
}
