// Component gallery (WEB-03): every @retailos/ui component in its variants, light and dark, to
// compare with the prototype (../Doc/prototype/), and the UI languages (WEB-04). Only in
// `pnpm --filter admin dev`; a production build answers "Page not found". The page's own text isn't
// translated: it is a developer page.
import { LANGUAGES, setLanguage, useTranslation } from "@retailos/i18n";
import {
  Button,
  Dialog,
  DialogClose,
  DialogContent,
  DialogFooter,
  DialogTrigger,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextField,
  useToast,
  type ButtonSize,
  type ButtonVariant,
} from "@retailos/ui";
import { createFileRoute, notFound } from "@tanstack/react-router";
import { useState, type ReactNode } from "react";
import { i18n } from "../../i18n";

export const Route = createFileRoute("/dev/ui")({
  beforeLoad: () => {
    if (!import.meta.env.DEV) {
      throw notFound();
    }
  },
  component: Gallery,
});

const variants: ButtonVariant[] = ["primary", "secondary", "ghost", "danger", "danger-outline"];
const sizes: ButtonSize[] = ["sm", "md", "lg", "xl"];

const rows = [
  { sku: "MLK-400", name: "Anchor milk powder 400 g", stock: "24", price: "1,150.00" },
  { sku: "RCE-5KG", name: "Basmati rice 5 kg", stock: "8", price: "2,480.00" },
  { sku: "PCM-500", name: "Paracetamol 500 mg strip", stock: "120", price: "45.00" },
];

function Gallery() {
  const toast = useToast();
  const [theme, setTheme] = useState(
    () =>
      document.documentElement.dataset["theme"] ??
      (matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light"),
  );
  const [picked, setPicked] = useState("RCE-5KG");
  const { t, i18n: current } = useTranslation();

  function switchTheme(next: string) {
    document.documentElement.dataset["theme"] = next;
    setTheme(next);
  }

  return (
    <div className="mx-auto flex max-w-5xl flex-col gap-10 p-8">
      <header className="flex items-center gap-4">
        <h1 className="m-0 flex-1 text-2xl/8 font-semibold tracking-[-.02em]">Component gallery</h1>
        <div
          role="group"
          aria-label="Language"
          className="flex gap-1 rounded-control bg-subtle p-1"
        >
          {LANGUAGES.map(({ code, name, short }) => (
            <Button
              key={code}
              size="sm"
              variant={current.language === code ? "secondary" : "ghost"}
              aria-pressed={current.language === code}
              lang={code}
              title={name}
              onClick={() => void setLanguage(i18n, code)}
            >
              {short}
            </Button>
          ))}
        </div>
        <Button size="sm" onClick={() => switchTheme(theme === "dark" ? "light" : "dark")}>
          {theme === "dark" ? "Light theme" : "Dark theme"}
        </Button>
      </header>

      <Section title="Languages">
        <p className="m-0">
          {t("admin.dashboard.title")} · {t("admin.notFound.title")} · {t("admin.notFound.back")}
        </p>
        <TextField label={t("admin.notFound.title")} defaultValue={t("admin.notFound.back")} />
      </Section>

      <Section title="Buttons">
        {sizes.map((size) => (
          <div key={size} className="flex flex-wrap items-center gap-3">
            {variants.map((variant) => (
              <Button key={variant} variant={variant} size={size}>
                {variant} {size}
              </Button>
            ))}
          </div>
        ))}
        <div className="flex flex-wrap items-center gap-3">
          <Button variant="primary" size="lg" shortcut="F10">
            Charge Rs 2,349.00
          </Button>
          <Button shortcut="F6">Hold bill</Button>
          <Button variant="primary" disabled>
            Disabled
          </Button>
        </div>
      </Section>

      <Section title="Text fields">
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField label="Product name" placeholder="e.g. Basmati rice 5 kg" />
          <TextField
            label="Barcode"
            hint="EAN-13 or the shop's own code"
            defaultValue="4796001234567"
          />
          <TextField
            label="Selling price"
            error="Must be more than the cost price"
            defaultValue="0.00"
          />
          <TextField label="SKU" readOnly defaultValue="RCE-5KG" />
        </div>
      </Section>

      <Section title="Table">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>SKU</TableHead>
              <TableHead>Product</TableHead>
              <TableHead numeric>Stock</TableHead>
              <TableHead numeric>Price (Rs)</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {rows.map((row) => (
              <TableRow
                key={row.sku}
                selected={row.sku === picked}
                onClick={() => setPicked(row.sku)}
                className="cursor-pointer"
              >
                <TableCell className="text-fg-muted">{row.sku}</TableCell>
                <TableCell>{row.name}</TableCell>
                <TableCell numeric>{row.stock}</TableCell>
                <TableCell numeric>{row.price}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </Section>

      <Section title="Dialog and toasts">
        <div className="flex flex-wrap gap-3">
          <Dialog>
            <DialogTrigger asChild>
              <Button>Open dialog</Button>
            </DialogTrigger>
            <DialogContent title="Adjust stock" description="Basmati rice 5 kg · CMB01">
              <TextField label="New quantity" defaultValue="8" />
              <DialogFooter>
                <DialogClose asChild>
                  <Button>Cancel</Button>
                </DialogClose>
                <DialogClose asChild>
                  <Button variant="primary" onClick={() => toast({ title: "Stock adjusted" })}>
                    Save
                  </Button>
                </DialogClose>
              </DialogFooter>
            </DialogContent>
          </Dialog>
          <Button
            onClick={() =>
              toast({
                title: "Line removed",
                action: {
                  label: "Undo",
                  altText: "Undo removing the line",
                  onClick: () => toast({ title: "Line restored", tone: "info" }),
                },
              })
            }
          >
            Toast with Undo
          </Button>
          <Button onClick={() => toast({ title: "Printer not connected", tone: "error" })}>
            Error toast
          </Button>
          <Button onClick={() => toast({ title: "Prices updated", tone: "info" })}>
            Info toast
          </Button>
        </div>
      </Section>
    </div>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-4">
      <h2 className="m-0 text-xs font-semibold uppercase tracking-[.06em] text-fg-muted">
        {title}
      </h2>
      {children}
    </section>
  );
}
