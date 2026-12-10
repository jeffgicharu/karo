/**
 * Text with its codes kept whole: admission numbers (MA-2023-0157), documents (INV-000003), amounts
 * (KES 18,500), M-Pesa and phone numbers never break across lines, even mid-sentence on a phone.
 */
const UNBREAKABLE = /(\b[A-Z]{2,4}-\d{3,}(?:-\d+)*\b|KES [\d,]+(?:\.\d{2})?|M-Pesa|\+254 \d{3} \d{3} \d{3})/;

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
