// A-20 Products and A-21 the product editor in the DOM with the app's real routes (CATL-03),
// against a fake server.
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

type Row = Record<string, unknown>;

const server = vi.hoisted(() => ({
  products: [] as Row[],
  packs: {} as Record<string, Row>,
  sent: [] as {
    method: string;
    path: string;
    query: URLSearchParams;
    ifMatch: string | null;
    body: unknown;
  }[],
}));

vi.mock("../auth/api", () => {
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  const fetch = async (input: RequestInfo | URL) => {
    const request = input as Request;
    const url = new URL(request.url);
    const path = url.pathname;
    // CATL-08: the image is a multipart upload, not JSON.
    const imageOf = /^\/api\/v1\/products\/([^/]+)\/image$/.exec(path)?.[1];
    if (imageOf) {
      const form = request.method === "POST" ? await request.formData() : undefined;
      const file = form?.get("file");
      server.sent.push({
        method: request.method,
        path,
        query: url.searchParams,
        ifMatch: null,
        body: file instanceof File ? { name: file.name, type: file.type } : undefined,
      });
      const product = server.products.find((p) => p["id"] === imageOf) as Row;
      product["version"] = Number(product["version"]) + 1;
      if (request.method === "DELETE") {
        product["image"] = undefined;
        return new Response(null, { status: 204 });
      }
      const image = {
        url: "https://files.example.lk/photo.png?X-Amz-Expires=300",
        contentType: "image/png",
        sizeBytes: 68,
        sha256: "ab12",
      };
      product["image"] = image;
      return json(image);
    }
    const text = await request.text();
    const body = (text ? JSON.parse(text) : undefined) as Row | undefined;
    server.sent.push({
      method: request.method,
      path,
      query: url.searchParams,
      ifMatch: request.headers.get("If-Match"),
      body,
    });
    const productId = /^\/api\/v1\/products\/([^/]+)$/.exec(path)?.[1];
    const archive = /^\/api\/v1\/products\/([^/]+)\/(archive|restore)$/.exec(path);
    const packsOf = /^\/api\/v1\/skus\/([^/]+)\/unit-conversions$/.exec(path)?.[1];
    const find = (id: string | undefined) => server.products.find((p) => p["id"] === id);
    if (archive) {
      const product = find(archive[1]) as Row;
      Object.assign(product, {
        archived: archive[2] === "archive",
        version: Number(product["version"]) + 1,
      });
      return json(product);
    }
    if (productId && request.method === "GET") return json(find(productId));
    if (productId && request.method === "PUT") {
      const product = find(productId) as Row;
      Object.assign(product, { nameSi: undefined, nameTa: undefined, brandId: undefined }, body, {
        version: Number(product["version"]) + 1,
      });
      return json(product);
    }
    const barcodes = /^\/api\/v1\/skus\/([^/]+)\/barcodes(?:\/([^/]+))?$/.exec(path);
    if (barcodes) {
      const sku = server.products
        .flatMap((p) => p["skus"] as Row[])
        .find((x) => x["id"] === barcodes[1]) as Row;
      const list = (sku["barcodes"] as Row[] | undefined) ?? [];
      if (request.method === "DELETE") {
        sku["barcodes"] = list.filter((b) => b["code"] !== barcodes[2]);
        return new Response(null, { status: 204 });
      }
      if (body?.["code"] === "4791234567892") {
        return new Response(
          JSON.stringify({
            title: "Invalid request",
            status: 400,
            code: "VAL-001",
            errors: [
              {
                field: "code",
                code: "CHECK_DIGIT",
                message: "The last digit doesn't match: scan it again or check the number",
              },
            ],
          }),
          { status: 400, headers: { "content-type": "application/problem+json" } },
        );
      }
      sku["barcodes"] = [...list, body];
      return json(body, 201);
    }
    const skuOf = /^\/api\/v1\/products\/([^/]+)\/skus$/.exec(path)?.[1];
    const skuId = /^\/api\/v1\/skus\/([^/]+)$/.exec(path)?.[1];
    if (skuOf) {
      const sku: Row = { id: "s-2", archived: false, version: 0, soldByWeight: false, ...body };
      (find(skuOf)?.["skus"] as Row[]).push(sku);
      server.packs["s-2"] = {
        skuId: "s-2",
        baseUnitId: body?.["baseUnitId"],
        packs: [],
        version: 0,
      };
      return json(sku, 201);
    }
    if (skuId) {
      for (const product of server.products) {
        const skus = product["skus"] as Row[];
        const at = skus.findIndex((x) => x["id"] === skuId);
        if (at < 0) continue;
        if (body?.["archived"] && skus.filter((x) => !x["archived"]).length <= 1) {
          return new Response(
            JSON.stringify({
              title: "Invalid request",
              status: 400,
              code: "VAL-001",
              errors: [
                {
                  field: "archived",
                  code: "LAST_SKU",
                  message: "A product keeps at least one active SKU: archive the product instead",
                },
              ],
            }),
            { status: 400, headers: { "content-type": "application/problem+json" } },
          );
        }
        skus[at] = { ...skus[at], ...body, version: Number(skus[at]?.["version"]) + 1 };
        return json(skus[at]);
      }
    }
    if (packsOf && request.method === "GET") return json(server.packs[packsOf]);
    if (packsOf && request.method === "PUT") {
      const before = server.packs[packsOf] as Row;
      server.packs[packsOf] = { ...before, ...body, version: Number(before["version"]) + 1 };
      return json(server.packs[packsOf]);
    }
    switch (`${request.method} ${path}`) {
      case "GET /api/v1/products":
        return json({
          items: server.products.filter(
            (p) =>
              !url.searchParams.get("q") ||
              String(p["name"]).includes(url.searchParams.get("q") ?? ""),
          ),
          last: true,
        });
      case "POST /api/v1/products": {
        const sku: Row = { id: "s-new", ...(body?.["sku"] as Row), archived: false, version: 0 };
        const made = { id: "p-new", ...body, skus: [sku], archived: false, version: 0 };
        server.products.push(made);
        server.packs["s-new"] = {
          skuId: "s-new",
          baseUnitId: sku["baseUnitId"],
          packs: [],
          version: 0,
        };
        return json(made, 201);
      }
      case "GET /api/v1/categories":
        return json([
          { id: "c-ph", name: "Pharmacy", sortOrder: 0, archived: false, version: 0 },
          {
            id: "c-pain",
            parentId: "c-ph",
            name: "Pain relief",
            sortOrder: 0,
            archived: false,
            version: 0,
          },
          { id: "c-gr", name: "Grocery", sortOrder: 1, archived: false, version: 0 },
        ]);
      case "GET /api/v1/brands":
        return json([{ id: "b-gsk", name: "GSK", archived: false, version: 0 }]);
      case "GET /api/v1/units":
        return json([
          {
            id: "u-box",
            name: "Box",
            symbol: "box",
            decimals: 0,
            archived: false,
            inUse: true,
            version: 0,
          },
          {
            id: "u-strip",
            name: "Strip",
            symbol: "str",
            decimals: 0,
            archived: false,
            inUse: true,
            version: 0,
          },
        ]);
      case "GET /api/v1/tax-rates":
        return json([
          { id: "t-vat", name: "VAT standard", rate: "18.0000", validFrom: "2024-01-01" },
          { id: "t-ex", name: "VAT exempt", rate: "0.0000", validFrom: "2024-01-01" },
        ]);
      default:
        return new Response("not found", { status: 404 });
    }
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  server.products = [
    {
      id: "p-pan",
      name: "Panadol 500mg",
      nameSi: "පැනඩෝල්",
      categoryId: "c-pain",
      brandId: "b-gsk",
      taxRateId: "t-ex",
      batchTracked: true,
      archived: false,
      skus: [
        {
          id: "s-pan",
          skuCode: "PAN-500",
          variantLabel: "500 mg",
          baseUnitId: "u-strip",
          archived: false,
          barcodes: [{ code: "4791234567891", type: "EAN13" }],
          version: 3,
        },
      ],
      version: 2,
    },
  ];
  server.packs = {
    "s-pan": {
      skuId: "s-pan",
      baseUnitId: "u-strip",
      packs: [{ unitId: "u-box", factor: "10.000" }],
      version: 3,
    },
  };
  server.sent = [];
});

async function renderAt(path: string, profile: Profile = ownerProfile) {
  const auth = fakeAuth({ status: "signedIn", profile });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: [path] }),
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
  return router;
}

const sent = (method: string, path: string) =>
  server.sent.filter((r) => r.method === method && r.path === path);

describe("A-20 products", () => {
  it("lists the products with their SKUs, category path, brand and tax rate", async () => {
    await renderAt("/products");

    const list = await screen.findByRole("list", { name: "Products" });
    const row = within(list).getByRole("listitem");
    expect(within(row).getByRole("link", { name: "Panadol 500mg" })).toBeInTheDocument();
    expect(within(row).getByText("PAN-500 · 500 mg")).toBeInTheDocument();
    expect(await within(row).findByText("Pharmacy › Pain relief")).toBeInTheDocument();
    expect(await within(row).findByText("GSK")).toBeInTheDocument();
    expect(within(row).getByText("Batches")).toBeInTheDocument();
  });

  it("searches and filters on the server", async () => {
    const user = userEvent.setup();
    await renderAt("/products");

    await user.type(await screen.findByLabelText("Search"), "Pana");
    await user.selectOptions(screen.getByLabelText("Category"), "Pharmacy");
    await user.selectOptions(screen.getByLabelText("Status"), "Archived");

    await waitFor(() => {
      const query = sent("GET", "/api/v1/products").at(-1)?.query;
      expect(query?.get("q")).toBe("Pana");
      expect(query?.get("categoryId")).toBe("c-ph");
      expect(query?.get("status")).toBe("ARCHIVED");
    });
  });
});

describe("A-21 product editor", () => {
  it("creates a product with its first SKU and opens it", async () => {
    const user = userEvent.setup();
    const router = await renderAt("/products/new");

    await user.type(await screen.findByLabelText("Name in English"), "Samaposha");
    await user.selectOptions(screen.getByLabelText("Category"), "Grocery");
    await user.selectOptions(screen.getByLabelText("Tax rate"), "VAT standard");
    await user.type(screen.getByLabelText("SKU code"), "SAM-1");
    await user.selectOptions(screen.getByLabelText("Counted in"), "Box");
    await user.type(screen.getByLabelText(/^Barcode/), "036000291452");
    await user.click(screen.getByRole("button", { name: "Create product" }));

    await waitFor(() => expect(sent("POST", "/api/v1/products")).toHaveLength(1));
    expect(sent("POST", "/api/v1/products")[0]?.body).toEqual({
      name: "Samaposha",
      categoryId: "c-gr",
      taxRateId: "t-vat",
      batchTracked: false,
      sku: {
        skuCode: "SAM-1",
        baseUnitId: "u-box",
        barcode: { code: "036000291452", type: "EAN13" },
      },
    });
    await waitFor(() => expect(router.state.location.pathname).toBe("/products/p-new"));
    expect(await screen.findByText("Samaposha added")).toBeInTheDocument();
  });

  it("saves the details from the version read", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    const name = await screen.findByLabelText("Name in English");
    expect(screen.getByLabelText("Category")).toHaveValue("c-pain");
    expect(screen.getByLabelText("Tax rate")).toHaveValue("t-ex");
    expect(screen.getByLabelText(/Keep stock in batches/)).toBeChecked();
    await user.clear(name);
    await user.type(name, "Panadol Extra");
    await user.selectOptions(screen.getByLabelText("Brand"), "No brand");
    await user.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => expect(sent("PUT", "/api/v1/products/p-pan")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/products/p-pan")[0]).toMatchObject({
      ifMatch: '"2"',
      body: {
        name: "Panadol Extra",
        nameSi: "පැනඩෝල්",
        categoryId: "c-pain",
        taxRateId: "t-ex",
        batchTracked: true,
      },
    });
    expect(sent("PUT", "/api/v1/products/p-pan")[0]?.body).not.toHaveProperty("brandId");
  });

  it("archives a product", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    const details = await screen.findByRole("region", { name: "Panadol 500mg" });
    await user.click(within(details).getByRole("button", { name: "Archive" }));

    await waitFor(() => expect(sent("POST", "/api/v1/products/p-pan/archive")).toHaveLength(1));
    expect(await screen.findByText(/This product is archived/)).toBeInTheDocument();
  });

  it("changes an SKU's packs from the SKU's version", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    const packs = await screen.findByRole("list", { name: "Packs of PAN-500" });
    expect(within(packs).getByLabelText("Holds")).toHaveValue("10");
    const save = screen.getByRole("button", { name: "Save packs" });
    expect(save).toBeDisabled();

    await user.clear(within(packs).getByLabelText("Holds"));
    await user.type(within(packs).getByLabelText("Holds"), "2.5");
    await user.click(save);

    await waitFor(() => expect(sent("PUT", "/api/v1/skus/s-pan/unit-conversions")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/skus/s-pan/unit-conversions")[0]).toMatchObject({
      ifMatch: '"3"',
      body: { packs: [{ unitId: "u-box", factor: "2.5" }] },
    });
  });

  it("adds a variant sold by weight", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    await user.click(await screen.findByRole("button", { name: "Add variant" }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText("SKU code"), "PAN-LOOSE");
    await user.selectOptions(within(dialog).getByLabelText("Counted in"), "Box");
    await user.click(within(dialog).getByLabelText(/Sold by weight/));
    await user.type(within(dialog).getByLabelText(/Reorder level/), "12.5");
    await user.click(within(dialog).getByRole("button", { name: "Add variant" }));

    await waitFor(() => expect(sent("POST", "/api/v1/products/p-pan/skus")).toHaveLength(1));
    expect(sent("POST", "/api/v1/products/p-pan/skus")[0]?.body).toEqual({
      skuCode: "PAN-LOOSE",
      baseUnitId: "u-box",
      soldByWeight: true,
      reorderLevel: "12.5",
    });
  });

  it("changes a variant but not its unit, from the version read", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    await user.click(await screen.findByRole("button", { name: "Change PAN-500" }));
    const dialog = await screen.findByRole("dialog");
    expect(within(dialog).getByLabelText("Counted in")).toBeDisabled();
    await user.clear(within(dialog).getByLabelText("Variant"));
    await user.type(within(dialog).getByLabelText("Variant"), "500 mg strip");
    await user.click(within(dialog).getByRole("button", { name: "Save" }));

    await waitFor(() => expect(sent("PUT", "/api/v1/skus/s-pan")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/skus/s-pan")[0]).toMatchObject({
      ifMatch: '"3"',
      body: {
        skuCode: "PAN-500",
        variantLabel: "500 mg strip",
        soldByWeight: false,
        archived: false,
      },
    });
  });

  it("says why the last active variant can't be archived", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    const sku = await screen.findByRole("listitem", { name: "PAN-500" });
    await user.click(within(sku).getByRole("button", { name: "Archive" }));

    expect(
      await within(sku).findByText(
        "A product keeps at least one active SKU: archive the product instead",
      ),
    ).toBeInTheDocument();
  });

  it("adds a barcode on a pack, its type worked out from the scan", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    await user.click(await screen.findByRole("button", { name: "Add barcode · PAN-500" }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/^Barcode/), "09501101020917");
    expect(within(dialog).getByLabelText(/^Type/)).toHaveValue("GS1_DM");
    await user.selectOptions(within(dialog).getByLabelText("On"), "1 Box = 10 Strip");
    await user.click(within(dialog).getByRole("button", { name: "Add barcode" }));

    await waitFor(() => expect(sent("POST", "/api/v1/skus/s-pan/barcodes")).toHaveLength(1));
    expect(sent("POST", "/api/v1/skus/s-pan/barcodes")[0]?.body).toEqual({
      code: "09501101020917",
      type: "GS1_DM",
      unitId: "u-box",
    });
    expect(await screen.findByText("Box pack")).toBeInTheDocument();
  });

  it("takes a whole scanned 2D code as a GS1 2D code (CATL-06)", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    await user.click(await screen.findByRole("button", { name: "Add barcode · PAN-500" }));
    const dialog = await screen.findByRole("dialog");
    await user.type(
      within(dialog).getByLabelText(/^Barcode/),
      "(01)09501101020917(17)270930(10)A123",
    );
    expect(within(dialog).getByLabelText(/^Type/)).toHaveValue("GS1_DM");
    await user.click(within(dialog).getByRole("button", { name: "Add barcode" }));

    await waitFor(() => expect(sent("POST", "/api/v1/skus/s-pan/barcodes")).toHaveLength(1));
    expect(sent("POST", "/api/v1/skus/s-pan/barcodes")[0]?.body).toMatchObject({
      code: "(01)09501101020917(17)270930(10)A123",
      type: "GS1_DM",
    });
  });

  it("uploads an image of the product and removes it (CATL-08)", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    expect(await screen.findByText("No image yet")).toBeInTheDocument();
    const photo = new File([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], "pack.png", {
      type: "image/png",
    });
    await user.upload(screen.getByLabelText("Choose an image file"), photo);

    await waitFor(() => expect(sent("POST", "/api/v1/products/p-pan/image")).toHaveLength(1));
    expect(sent("POST", "/api/v1/products/p-pan/image")[0]?.body).toEqual({
      name: "pack.png",
      type: "image/png",
    });
    expect(await screen.findByRole("img", { name: "Photo of Panadol 500mg" })).toHaveAttribute(
      "src",
      "https://files.example.lk/photo.png?X-Amz-Expires=300",
    );

    await user.click(screen.getByRole("button", { name: "Remove the image" }));
    await waitFor(() => expect(sent("DELETE", "/api/v1/products/p-pan/image")).toHaveLength(1));
    expect(await screen.findByText("No image yet")).toBeInTheDocument();
  });

  it("keeps what is typed when a new image raises the version (CATL-08)", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    const name = await screen.findByLabelText(/^Name in English/);
    await user.clear(name);
    await user.type(name, "Panadol Extra");
    await user.upload(
      screen.getByLabelText("Choose an image file"),
      new File([new Uint8Array([1])], "pack.jpg", { type: "image/jpeg" }),
    );
    await screen.findByRole("img", { name: /^Photo of/ });
    await user.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => expect(sent("PUT", "/api/v1/products/p-pan")).toHaveLength(1));
    expect(screen.getByLabelText(/^Name in English/)).toHaveValue("Panadol Extra");
    expect(sent("PUT", "/api/v1/products/p-pan")[0]?.ifMatch).toBe('"3"');
  });

  it("refuses a GIF or a file over 5 MB before sending it (CATL-08)", async () => {
    const user = userEvent.setup({ applyAccept: false });
    await renderAt("/products/p-pan");

    await user.upload(
      await screen.findByLabelText("Choose an image file"),
      new File(["GIF89a"], "pack.gif", { type: "image/gif" }),
    );
    expect(await screen.findByText("Use a PNG or JPG file.")).toBeInTheDocument();
    await user.upload(
      screen.getByLabelText("Choose an image file"),
      new File([new Uint8Array(5 * 1024 * 1024 + 1)], "pack.png", { type: "image/png" }),
    );
    expect(await screen.findByText("Use a file of 5 MB or less.")).toBeInTheDocument();
    expect(sent("POST", "/api/v1/products/p-pan/image")).toHaveLength(0);
  });

  it("shows a wrong check digit on the barcode", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    await user.click(await screen.findByRole("button", { name: "Add barcode · PAN-500" }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/^Barcode/), "4791234567892");
    await user.click(within(dialog).getByRole("button", { name: "Add barcode" }));

    expect(
      await within(dialog).findByText(
        "The last digit doesn't match: scan it again or check the number",
      ),
    ).toBeInTheDocument();
  });

  it("removes a barcode", async () => {
    const user = userEvent.setup();
    await renderAt("/products/p-pan");

    await user.click(await screen.findByRole("button", { name: "Remove barcode 4791234567891" }));

    await waitFor(() =>
      expect(sent("DELETE", "/api/v1/skus/s-pan/barcodes/4791234567891")).toHaveLength(1),
    );
    expect(
      await screen.findByText("No barcodes yet: add one so it can be scanned."),
    ).toBeInTheDocument();
  });

  it("is read-only for someone who receives stock", async () => {
    await renderAt("/products/p-pan", profileWith("stock.receive"));

    expect(await screen.findByLabelText("Name in English")).toBeDisabled();
    expect(
      screen.getByText("Only someone who edits the catalog can change products."),
    ).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Save" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Save packs" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add variant" })).not.toBeInTheDocument();
    expect(screen.getByText("4791234567891")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Add barcode/ })).not.toBeInTheDocument();
    expect(screen.getByText("No image yet")).toBeInTheDocument();
    expect(screen.queryByLabelText("Choose an image file")).not.toBeInTheDocument();
  });
});
