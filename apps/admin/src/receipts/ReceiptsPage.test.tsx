// A-84 Receipts & templates in the DOM with the app's real routes (ADMA-09), against a fake server.
import { createApiClient } from "@retailos/api-client";
import { ToastProvider } from "@retailos/ui";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryHistory, createRouter, RouterProvider } from "@tanstack/react-router";
import { render, screen, waitFor, within } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AuthContext } from "../auth/AuthProvider";
import type { Profile } from "../auth/session";
import { fakeAuth, ownerProfile, profileWith } from "../auth/testing";
import { routeTree } from "../routeTree.gen";
import { sessionFrom, SessionContext } from "../session";
import { RouteError } from "../shell/RouteError";
import { receiptText, type PreviewInput } from "./preview";

type Row = Record<string, unknown>;

const server = vi.hoisted(() => ({
  settings: {} as Row,
  changed: false,
  sent: [] as { method: string; path: string; ifMatch: string | null; body: unknown }[],
}));

vi.mock("../auth/api", () => {
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  const fetch = async (input: RequestInfo | URL) => {
    const request = input as Request;
    const path = new URL(request.url).pathname;
    const text = await request.text();
    const body = (text ? JSON.parse(text) : undefined) as Row | undefined;
    server.sent.push({
      method: request.method,
      path,
      ifMatch: request.headers.get("If-Match"),
      body,
    });
    switch (`${request.method} ${path}`) {
      case "GET /api/v1/tenant/settings":
        return json(server.settings);
      case "PUT /api/v1/tenant/settings":
        if (server.changed) {
          return new Response(
            JSON.stringify({
              title: "Changed by someone else",
              status: 412,
              code: "REQ-006",
              detail: "Reload and make your change again.",
            }),
            { status: 412, headers: { "content-type": "application/problem+json" } },
          );
        }
        server.settings = { ...body, version: Number(server.settings["version"]) + 1 };
        return json(server.settings);
      case "GET /api/v1/tenant":
        return json({
          name: "Galle Fort Books",
          address: "12 Church Street, Galle",
          vatNumber: "114128890-7000",
          version: 3,
        });
      default:
        return new Response("not found", { status: 404 });
    }
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  server.settings = {
    headerLine1: "",
    headerLine2: "",
    phone: "",
    returnPolicy: "",
    footer: "Thank you! Come again",
    printLogo: false,
    printCashier: true,
    printVatBreakdown: true,
    printBarcode: true,
    printQr: false,
    languages: "EN",
    paperWidth: "80",
    taxInvoicePaper: "A4",
    version: 0,
  };
  server.changed = false;
  server.sent = [];
});

async function renderPage(profile: Profile = ownerProfile) {
  const auth = fakeAuth({ status: "signedIn", profile });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: ["/settings/receipts"] }),
    defaultErrorComponent: RouteError,
  });
  render(
    <SessionContext value={sessionFrom(profile, () => undefined)}>
      <AuthContext value={auth}>
        <QueryClientProvider client={queryClient}>
          <ToastProvider>
            <RouterProvider router={router} />
          </ToastProvider>
        </QueryClientProvider>
      </AuthContext>
    </SessionContext>,
  );
  await screen.findByRole("heading", { level: 1 });
}

const preview = () => screen.findByLabelText("Sample receipt");

describe("A-84 receipts", () => {
  it("previews the saved template, with the business name for an empty header", async () => {
    await renderPage();

    const receipt = await preview();
    expect(receipt).toHaveTextContent("Galle Fort Books");
    expect(receipt).toHaveTextContent("12 Church Street, Galle");
    expect(receipt).toHaveTextContent("VAT Reg 114128890-7000");
    expect(receipt).toHaveTextContent("Receipt CMB01-R01-000155");
    expect(receipt).toHaveTextContent("Cashier Sachini K.");
    expect(receipt).toHaveTextContent("incl. VAT 18%");
    expect(receipt).toHaveTextContent("Thank you! Come again");
    expect(receipt).not.toHaveTextContent("Scan for e-receipt");
    expect(screen.getByRole("button", { name: "Save template" })).toBeDisabled();
  });

  it("follows the form as it changes, and saves every setting with the version read", async () => {
    await renderPage();
    await preview();

    await userEvent.type(screen.getByLabelText("Line 1 (business name)"), "GALLE FORT BOOKS");
    await userEvent.click(screen.getByLabelText("VAT breakdown"));
    await userEvent.click(screen.getByLabelText("QR code for an e-receipt"));
    await userEvent.selectOptions(screen.getByLabelText("Product names in"), "EN_SI");

    const receipt = await preview();
    expect(receipt).toHaveTextContent("GALLE FORT BOOKS");
    expect(receipt).not.toHaveTextContent("incl. VAT");
    expect(receipt).toHaveTextContent("Scan for e-receipt");
    expect(receipt).toHaveTextContent("පැරසිටමෝල්");

    await userEvent.click(screen.getByRole("button", { name: "Save template" }));

    expect(await screen.findByText("Receipt template saved")).toBeInTheDocument();
    const put = server.sent.find((r) => r.method === "PUT");
    expect(put?.ifMatch).toBe('"0"');
    expect(put?.body).toEqual({
      headerLine1: "GALLE FORT BOOKS",
      headerLine2: "",
      phone: "",
      returnPolicy: "",
      footer: "Thank you! Come again",
      printLogo: false,
      printCashier: true,
      printVatBreakdown: false,
      printBarcode: true,
      printQr: true,
      languages: "EN_SI",
      paperWidth: "80",
      taxInvoicePaper: "A4",
    });
    await waitFor(() =>
      expect(screen.getByRole("button", { name: "Save template" })).toBeDisabled(),
    );
  });

  it("counts each line's characters against the paper, and says what 58 mm cuts", async () => {
    await renderPage();
    await preview();
    const policy = screen.getByLabelText("Return policy");

    await userEvent.type(policy, "Returns within 14 days with a receipt");
    expect(screen.getByText("37 of 42 characters")).toBeInTheDocument();

    await userEvent.selectOptions(screen.getByLabelText("Receipt paper"), "58");
    expect(
      screen.getByText("37 of 32 characters: the rest is cut on this paper"),
    ).toBeInTheDocument();
    expect(await preview()).toHaveTextContent("Returns within 14 days with a re");
    expect(await preview()).not.toHaveTextContent("with a receipt");
  });

  it("discards changes", async () => {
    await renderPage();
    await preview();
    await userEvent.type(screen.getByLabelText("Phone"), "0912234567");

    await userEvent.click(screen.getByRole("button", { name: "Discard" }));

    expect(screen.getByLabelText("Phone")).toHaveValue("");
    expect(screen.getByRole("button", { name: "Save template" })).toBeDisabled();
  });

  it("says when someone else saved first", async () => {
    server.changed = true;
    await renderPage();
    await preview();
    await userEvent.type(screen.getByLabelText("Phone"), "0912234567");

    await userEvent.click(screen.getByRole("button", { name: "Save template" }));

    expect(await screen.findByText(/Changed by someone else/)).toBeInTheDocument();
  });

  it("asks for a logo when it should print one and there is none", async () => {
    await renderPage();
    await preview();

    await userEvent.click(screen.getByLabelText("Logo"));

    const card = screen.getByRole("region", { name: "Preview" });
    expect(within(card).getByText("LOGO")).toBeInTheDocument();
    expect(within(card).getByRole("link", { name: "Business" })).toHaveAttribute(
      "href",
      "/settings/business",
    );
  });

  it("isn't for someone without tenant.settings in every branch", async () => {
    await renderPage(profileWith("device.manage"));

    expect(
      await screen.findByRole("heading", { level: 2, name: "This page isn't for you" }),
    ).toBeInTheDocument();
    expect(server.sent).toHaveLength(0);
  });

  it("is in the menu for an owner", async () => {
    await renderPage();

    expect(await screen.findByRole("link", { name: "Receipts" })).toHaveAttribute(
      "href",
      "/settings/receipts",
    );
  });
});

describe("receiptText", () => {
  const input: PreviewInput = {
    headerLine1: "",
    headerLine2: "",
    phone: "011 250 4411",
    returnPolicy: "",
    footer: "",
    printCashier: false,
    printVatBreakdown: false,
    printBarcode: false,
    printQr: false,
    languages: "ALL",
    paperWidth: "80",
    business: { name: "Shop", address: "Street", vatNumber: "" },
    receiptNumber: "CMB01-R01-000001",
    printedAt: new Date("2026-12-28T04:30:00Z"),
  };

  it("lines up amounts on the paper's width and prints every chosen language", () => {
    const lines = receiptText(input).split("\n");
    expect(lines.find((l) => l.startsWith("TOTAL"))).toHaveLength(42);
    expect(lines).toContain("Tel 011 250 4411".padStart(29));
    expect(lines).toEqual(expect.arrayContaining(["පැරසිටමෝල්", "பாராசிட்டமால்"]));
    expect(lines.some((l) => l.includes("VAT"))).toBe(false);

    const narrow = receiptText({ ...input, paperWidth: "58" }).split("\n");
    expect(narrow.find((l) => l.startsWith("TOTAL"))).toHaveLength(32);
  });
});
