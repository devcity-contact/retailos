// The receipt preview of A-84 (ADMA-09): a sample sale laid out as the register prints it, in a
// fixed-width font, from the settings in the form. The sample and the receipt's own words are the
// printed document's, not the app's: receipts print in English, with product names in the chosen
// second languages (the register's receipt printing comes with the checkout tasks).
import { LINE, NARROW_LINE } from "./api";

export interface PreviewInput {
  headerLine1: string;
  headerLine2: string;
  phone: string;
  returnPolicy: string;
  footer: string;
  printCashier: boolean;
  printVatBreakdown: boolean;
  printBarcode: boolean;
  printQr: boolean;
  languages: string;
  paperWidth: string;
  /** Printed when the header lines are empty, and the VAT number when there is one. */
  business: { name: string; address: string; vatNumber: string };
  receiptNumber: string;
  printedAt: Date;
}

/** A sample product name in each language the receipt can print. */
const ITEM = { en: "Paracetamol 500mg", si: "පැරසිටමෝල්", ta: "பாராசிட்டமால்" };

export const lineWidth = (paperWidth: string) => (paperWidth === "58" ? NARROW_LINE : LINE);

export function receiptText(input: PreviewInput): string {
  const width = lineWidth(input.paperWidth);
  const cut = (text: string) => text.slice(0, width);
  const centre = (text: string) =>
    " ".repeat(Math.max(0, Math.floor((width - text.length) / 2))) + cut(text);
  const both = (left: string, right: string) =>
    cut(left + right.padStart(Math.max(1, width - left.length)));
  const rule = "-".repeat(width);
  const names = [ITEM.en];
  if (input.languages === "EN_SI" || input.languages === "ALL") names.push(ITEM.si);
  if (input.languages === "EN_TA" || input.languages === "ALL") names.push(ITEM.ta);
  const date = input.printedAt.toLocaleDateString("en-GB");
  const time = input.printedAt.toLocaleTimeString("en-GB", { hour: "2-digit", minute: "2-digit" });

  const out = [
    centre(input.headerLine1 || input.business.name),
    centre(input.headerLine2 || input.business.address),
  ];
  if (input.phone) out.push(centre(`Tel ${input.phone}`));
  if (input.business.vatNumber) out.push(centre(`VAT Reg ${input.business.vatNumber}`));
  out.push(rule, cut(`Receipt  ${input.receiptNumber}`), cut(`Date     ${date} ${time}`));
  if (input.printCashier) out.push("Cashier  Sachini K.");
  out.push(rule, ...names.map(cut), both("  2 x 32.00", "64.00"));
  out.push("Shampoo 340ml", both("  1 x 1,090.00", "1,090.00"), rule);
  out.push(both("TOTAL", "Rs 1,154.00"));
  if (input.printVatBreakdown) {
    out.push(both("  incl. VAT 18%", "166.27"), both("  VAT exempt items", "64.00"));
  }
  out.push(both("Cash", "2,000.00"), both("CHANGE", "846.00"), rule);
  if (input.returnPolicy) out.push(centre(input.returnPolicy));
  if (input.printBarcode) {
    out.push("", centre("|| ||| | |||| || ||| ||"), centre(input.receiptNumber));
  }
  if (input.printQr) out.push("", centre("[ QR ]  Scan for e-receipt"));
  if (input.footer) out.push("", centre(input.footer));
  return out.join("\n");
}
