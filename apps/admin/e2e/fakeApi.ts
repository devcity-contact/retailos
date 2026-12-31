// A made-up backend for the end-to-end tests (ADMA-01): Playwright answers the admin app's calls to
// the API, with the CORS headers a real server sends, so the production build runs without one.
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import type { Page, Route } from "@playwright/test";

const API = "http://localhost:8080";
const FILES = "https://files.retailos.test";

/** Every permission the server knows: the default person is an owner. */
const ALL = [
  "sale.create",
  "sale.discount.within_limit",
  "sale.discount.override",
  "sale.void_open",
  "refund.create.within_limit",
  "refund.create.above_limit",
  "price.override_at_till",
  "cash.drawer.no_sale",
  "shift.open_close",
  "shift.review_variance",
  "exception.resolve",
  "stock.receive",
  "stock.adjust",
  "batch.block",
  "catalog.edit",
  "price.edit",
  "customer.edit",
  "customer.credit.manage",
  "report.view",
  "report.view_profit",
  "tax.documents.view",
  "tax.documents.issue",
  "user.manage",
  "device.manage",
  "tenant.settings",
  "tenant.modules",
  "audit.view",
];

export const PROFILE = {
  id: "0193f6c2-0000-7000-8000-000000000001",
  fullName: "Sachini Kumari",
  email: "sachini@example.lk",
  tenantId: "0193f6c2-0000-7000-8000-0000000000aa",
  branches: [
    { id: "0193f6c2-0000-7000-8000-0000000000b1", code: "CMB01", name: "Colombo 03" },
    { id: "0193f6c2-0000-7000-8000-0000000000b2", code: "KDY01", name: "Kandy" },
    { id: "0193f6c2-0000-7000-8000-0000000000b3", code: "GAL01", name: "Galle" },
  ],
};

const token = () => ({
  accessToken: "e2e-token",
  tokenType: "Bearer",
  expiresAt: new Date(Date.now() + 10 * 60_000).toISOString(),
});

export interface Answer {
  status: number;
  body?: unknown;
  problem?: boolean;
}

/**
 * Answers the API paths the app calls; a refresh succeeds only while someone is signed in. `login`
 * may answer sign-in itself; undefined signs them in.
 */
export async function fakeApi(
  page: Page,
  {
    signedIn = true,
    login,
    setupDone = true,
    role = { name: "Owner", permissions: ALL },
    answers,
  }: {
    /** Who GET /api/v1/me says it is (ADMA-04): a role, with its permissions in every branch. */
    role?: { name: string; permissions: string[] };
    signedIn?: boolean;
    login?: (body: Record<string, string>) => Answer | undefined;
    /** false: the shop's onboarding (ADMA-03) has every step still to do. */
    setupDone?: boolean;
    /**
     * Answers a call before the fake does (ADMA-12), e.g. with a refusal or a server failure;
     * "offline" drops it as a lost connection would. Undefined lets the fake answer.
     */
    answers?: (call: { method: string; path: string }) => Answer | "offline" | undefined;
  } = {},
) {
  let session = signedIn;
  const catalog = catalogFake();
  const STEPS = ["BUSINESS", "TAX", "BRANCH", "REGISTER", "PRODUCTS", "STAFF"];
  const steps: Record<string, string> = Object.fromEntries(
    STEPS.map((step) => [step, setupDone ? "DONE" : "PENDING"]),
  );
  const progress = () => {
    const next = STEPS.find((step) => steps[step] === "PENDING");
    return {
      steps: STEPS.map((step) => ({ step, status: steps[step] })),
      ...(next ? { next } : {}),
      finished: !next,
    };
  };
  let tenant = { name: "Galle Fort Books", enabledModules: [] as string[], version: 0 };
  let branch = { id: "b-1", code: "GAL01", name: "Galle Fort", version: 0 };
  const registers: object[] = [];
  const device = {
    id: "dev-1",
    branchId: "b-1",
    registerCode: "R01",
    platform: "WINDOWS",
    status: "ACTIVE",
    appVersion: "1.6.0",
    online: true,
    lastSeenAt: new Date().toISOString(),
    attention: [] as string[],
    lastHeartbeat: { queueDepth: 0, blockedItems: 0, printerStatus: "OK" },
  };
  let receiptSettings: Record<string, unknown> = {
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
  const signIns: object[] = [
    {
      id: "s-here",
      userAgent: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0 Edg/131.0",
      startedAt: new Date().toISOString(),
      lastUsedAt: new Date().toISOString(),
      current: true,
    },
    {
      id: "s-phone",
      userAgent: "Mozilla/5.0 (Linux; Android 14) Chrome/131.0 Mobile",
      startedAt: new Date(Date.now() - 86_400_000).toISOString(),
      lastUsedAt: new Date(Date.now() - 3_600_000).toISOString(),
      current: false,
    },
  ];
  const users: object[] = [
    {
      id: PROFILE.id,
      fullName: PROFILE.fullName,
      email: PROFILE.email,
      status: "ACTIVE",
      roles: [{ roleId: "role-owner", roleName: "Owner" }],
      version: 0,
    },
  ];
  const origin = new URL(page.url() === "about:blank" ? "http://localhost:4173" : page.url())
    .origin;
  const cors = {
    "access-control-allow-origin": origin,
    "access-control-allow-credentials": "true",
    "access-control-allow-headers":
      "Authorization, Content-Type, Accept, Accept-Language, If-Match",
    "access-control-allow-methods": "GET, POST, PUT, PATCH, DELETE",
  };
  const answer = (route: Route, { status, body, problem }: Answer) =>
    route.fulfill({
      status,
      headers: {
        ...cors,
        "content-type": problem ? "application/problem+json" : "application/json",
      },
      body: body === undefined ? "" : JSON.stringify(body),
    });
  const refused = {
    status: 401,
    problem: true,
    body: { title: "Sign-in required", status: 401, code: "AUTH-001" },
  };

  // The file storage behind signed links (CATL-07): any file is the pack photo.
  await page.route(`${FILES}/**`, (route) =>
    route.fulfill({
      status: 200,
      contentType: "image/png",
      body: readFileSync(fileURLToPath(new URL("./pack.png", import.meta.url))),
    }),
  );
  await page.route(`${API}/api/v1/**`, async (route) => {
    const request = route.request();
    if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers: cors });
    const path = new URL(request.url()).pathname;
    const given = answers?.({ method: request.method(), path });
    if (given === "offline") return route.abort("internetdisconnected");
    if (given) return answer(route, given);
    const module = /^\/api\/v1\/tenant\/modules\/(\w+)$/.exec(path)?.[1];
    if (module) {
      const { enabled } = request.postDataJSON() as { enabled: boolean };
      tenant.enabledModules = enabled ? [module] : [];
      return answer(route, { status: 200, body: { key: module, enabled } });
    }
    const step = /^\/api\/v1\/onboarding\/(\w+)$/.exec(path)?.[1];
    if (step) {
      steps[step] = (request.postDataJSON() as { status: string }).status;
      return answer(route, { status: 200, body: progress() });
    }
    switch (path) {
      case "/api/v1/auth/refresh":
        return answer(route, session ? { status: 200, body: token() } : refused);
      case "/api/v1/me":
        return answer(
          route,
          session
            ? {
                status: 200,
                body: {
                  ...PROFILE,
                  roles: [{ id: "role-1", name: role.name, branchId: null }],
                  permissions: role.permissions.map((permission) => ({
                    permission,
                    allBranches: true,
                    branchIds: [],
                  })),
                  twoStepEnabled: false,
                  twoStepRequired: false,
                },
              }
            : refused,
        );
      case "/api/v1/me/language":
      case "/api/v1/me/password":
        return answer(route, { status: 204 });
      case "/api/v1/me/sessions":
        return answer(route, {
          status: 200,
          body: signIns,
        });
      case "/api/v1/me/sessions/s-phone":
        signIns.splice(1, 1);
        return answer(route, { status: 204 });
      case "/api/v1/auth/logout":
        session = false;
        return answer(route, { status: 204 });
      case "/api/v1/signup":
        return answer(route, { status: 201, body: { tenantId: PROFILE.tenantId } });
      case "/api/v1/signup/verify":
        return answer(route, { status: 204 });
      case "/api/v1/onboarding":
        return answer(route, { status: 200, body: progress() });
      case "/api/v1/tenant":
        if (request.method() === "PUT") {
          tenant = {
            ...tenant,
            ...(request.postDataJSON() as object),
            version: tenant.version + 1,
          };
        }
        return answer(route, { status: 200, body: tenant });
      case "/api/v1/tenant/plan":
        return answer(route, {
          status: 200,
          body: {
            plan: "LITE",
            effectivePlan: "BUSINESS",
            status: "TRIAL",
            trialEndsOn: "2027-01-20",
            limits: {
              branches: { allowed: 1, used: 1 },
              registers: { allowed: 2, used: 1 },
              users: { allowed: 5, used: 2 },
              products: {},
            },
          },
        });
      case "/api/v1/tenant/logo":
        return answer(route, {
          status: 404,
          problem: true,
          body: { title: "Not found", status: 404, code: "REQ-001" },
        });
      case "/api/v1/branches":
        if (request.method() === "POST") {
          const added = { id: "b-2", version: 0, ...(request.postDataJSON() as object) };
          return answer(route, { status: 201, body: added });
        }
        return answer(route, { status: 200, body: [branch] });
      case "/api/v1/branches/b-1":
        branch = { ...branch, ...(request.postDataJSON() as object), version: branch.version + 1 };
        return answer(route, { status: 200, body: branch });
      case "/api/v1/branches/b-1/registers":
        if (request.method() === "POST") {
          const register = {
            id: "r-1",
            active: true,
            version: 0,
            ...(request.postDataJSON() as object),
          };
          registers.push(register);
          return answer(route, { status: 201, body: register });
        }
        return answer(route, { status: 200, body: registers });
      case "/api/v1/registers/r-1": {
        const at = registers.findIndex((r) => (r as { id: string }).id === "r-1");
        const before = registers[at] as { version: number };
        registers[at] = {
          ...before,
          ...(request.postDataJSON() as object),
          version: before.version + 1,
        };
        return answer(route, { status: 200, body: registers[at] });
      }
      case "/api/v1/registers/r-1/enrollment-codes":
        return answer(route, {
          status: 201,
          body: {
            registerId: "r-1",
            code: "K7QM-3XZP-9WTB",
            expiresAt: new Date(Date.now() + 15 * 60_000).toISOString(),
          },
        });
      case "/api/v1/roles":
        return answer(route, {
          status: 200,
          body: [
            { id: "role-owner", name: "Owner", builtIn: true, permissions: ["user.manage"] },
            { id: "role-manager", name: "Manager", builtIn: true, permissions: ["sale.create"] },
          ],
        });
      case "/api/v1/users":
        if (request.method() === "POST") {
          const body = request.postDataJSON() as { fullName: string; email?: string };
          const added = {
            id: "u-2",
            fullName: body.fullName,
            ...(body.email ? { email: body.email } : {}),
            status: body.email ? "INVITED" : "ACTIVE",
            roles: [{ roleId: "role-manager", roleName: "Manager" }],
            version: 0,
          };
          users.push(added);
          return answer(route, { status: 201, body: added });
        }
        return answer(route, { status: 200, body: { items: users, last: true } });
      case "/api/v1/users/u-2/pin":
        return answer(route, { status: 204 });
      case "/api/v1/audit":
        return answer(route, {
          status: 200,
          body: {
            items: [
              {
                seq: 2,
                action: "branch.changed",
                actorId: PROFILE.id,
                entity: "branch",
                entityId: "b-1",
                before: { name: "Galle" },
                after: { name: "Galle Fort" },
                occurredAt: new Date().toISOString(),
                recordedAt: new Date().toISOString(),
              },
            ],
            last: true,
          },
        });
      case "/api/v1/tenant/settings":
        if (request.method() === "PUT") {
          receiptSettings = {
            ...(request.postDataJSON() as object),
            version: Number(receiptSettings["version"]) + 1,
          };
        }
        return answer(route, { status: 200, body: receiptSettings });
      case "/api/v1/devices":
        return answer(route, { status: 200, body: [device] });
      case "/api/v1/devices/dev-1":
        return answer(route, { status: 200, body: { device, recentHeartbeats: [] } });
      case "/api/v1/devices/dev-1/lock":
        Object.assign(device, { status: "LOCKED", online: false, attention: ["LOCKED"] });
        return answer(route, { status: 204 });
      case "/api/v1/permissions":
        return answer(route, {
          status: 200,
          body: [
            { key: "sale.create", area: "SALES", description: "Sell at the till" },
            { key: "user.manage", area: "ADMIN", description: "Manage staff" },
          ],
        });
      case "/api/v1/auth/mfa/setup":
        return answer(route, {
          status: 200,
          body: {
            otpauthUri: "otpauth://totp/RetailOS:e2e?secret=JBSWY3DPEHPK3PXP&issuer=RetailOS",
            secret: "JBSWY3DPEHPK3PXP",
          },
        });
      case "/api/v1/auth/mfa/confirm":
        return answer(route, { status: 200, body: { recoveryCodes: ["aaaa-bbbb", "cccc-dddd"] } });
      case "/api/v1/auth/password-reset":
        return answer(route, { status: 202 });
      case "/api/v1/auth/password-reset/confirm":
      case "/api/v1/auth/invitations/accept":
        return answer(route, { status: 204 });
      case "/api/v1/auth/login": {
        const result = login?.(request.postDataJSON() as Record<string, string>) ?? {
          status: 200,
          body: {
            ...token(),
            user: { id: PROFILE.id, fullName: PROFILE.fullName, email: PROFILE.email },
            tenantId: PROFILE.tenantId,
            branches: PROFILE.branches,
            twoStepSetupRequired: false,
          },
        };
        if (result.status === 200) session = true;
        return answer(route, result);
      }
      default: {
        const known = catalog(request.method(), path, request.postData());
        if (known) return answer(route, known);
        return answer(route, {
          status: 404,
          problem: true,
          body: { title: "Not found", status: 404, code: "REQ-001" },
        });
      }
    }
  });
}

/**
 * The shop's categories and brands (CATL-01): a pharmacy's tree, in the register's order, that the
 * page adds to, reorders, changes and archives as the server would.
 */
function catalogFake() {
  type Row = Record<string, unknown> & { id: string; version: number };
  const categories: Row[] = [
    {
      id: "c-pharmacy",
      name: "Pharmacy",
      sortOrder: 0,
      colour: "#3772FF",
      archived: false,
      version: 0,
    },
    {
      id: "c-pain",
      parentId: "c-pharmacy",
      name: "Pain relief",
      sortOrder: 0,
      archived: false,
      version: 0,
    },
    {
      id: "c-vitamins",
      parentId: "c-pharmacy",
      name: "Vitamins",
      sortOrder: 1,
      archived: false,
      version: 0,
    },
    {
      id: "c-grocery",
      name: "Grocery",
      sortOrder: 1,
      colour: "#15803D",
      archived: false,
      version: 0,
    },
    {
      id: "c-rice",
      parentId: "c-grocery",
      name: "Rice & grains",
      sortOrder: 0,
      archived: false,
      version: 0,
    },
    { id: "c-dairy", name: "Dairy", sortOrder: 2, colour: "#0F8B8D", archived: false, version: 0 },
  ];
  const brands: Row[] = [
    { id: "br-anchor", name: "Anchor", archived: false, version: 0 },
    { id: "br-maliban", name: "Maliban", archived: false, version: 0 },
    { id: "br-panadol", name: "Panadol", archived: false, version: 0 },
  ];
  const units: Row[] = [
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
      id: "u-kg",
      name: "Kilogram",
      symbol: "kg",
      decimals: 3,
      archived: false,
      inUse: true,
      version: 0,
    },
    {
      id: "u-pack",
      name: "Pack",
      symbol: "pack",
      decimals: 0,
      archived: false,
      inUse: false,
      version: 0,
    },
    {
      id: "u-pcs",
      name: "Piece",
      symbol: "pcs",
      decimals: 0,
      archived: false,
      inUse: true,
      version: 0,
    },
    {
      id: "u-strip",
      name: "Strip",
      symbol: "strip",
      decimals: 0,
      archived: false,
      inUse: true,
      version: 0,
    },
  ];
  const rates = [
    { id: "t-vat", name: "VAT standard", rate: "18.0000", validFrom: "2024-01-01" },
    { id: "t-zero", name: "VAT zero-rated", rate: "0.0000", validFrom: "2024-01-01" },
    { id: "t-exempt", name: "VAT exempt", rate: "0.0000", validFrom: "2024-01-01" },
  ];
  const sku = (id: string, skuCode: string, variantLabel: string, baseUnitId: string) => ({
    id,
    skuCode,
    variantLabel,
    baseUnitId,
    archived: false,
    barcodes: [] as Row[],
    version: 0,
  });
  /** A barcode as typed, with the type the admin app worked out (CATL-05). */
  const firstBarcode = (barcode: unknown) => (barcode ? [barcode as Row] : []);
  const products: Row[] = [
    {
      id: "p-anchor",
      name: "Anchor milk powder",
      nameSi: "ඇන්කර් කිරි පිටි",
      categoryId: "c-dairy",
      brandId: "br-anchor",
      taxRateId: "t-vat",
      batchTracked: true,
      archived: false,
      skus: [sku("s-anchor", "ANC-400", "400 g", "u-pcs")],
      version: 0,
    },
    {
      id: "p-panadol",
      name: "Panadol 500mg",
      nameSi: "පැනඩෝල්",
      nameTa: "பனடோல்",
      categoryId: "c-pain",
      brandId: "br-panadol",
      taxRateId: "t-exempt",
      batchTracked: true,
      archived: false,
      skus: [
        {
          ...sku("s-panadol", "PAN-500", "500 mg", "u-strip"),
          barcodes: [{ code: "4790123456780", type: "EAN13" }],
        },
      ],
      version: 0,
    },
    {
      id: "p-rice",
      name: "Samba rice",
      categoryId: "c-rice",
      taxRateId: "t-exempt",
      batchTracked: false,
      archived: false,
      skus: [sku("s-rice", "RICE-SMB", "", "u-kg")],
      version: 0,
    },
  ];
  const packs: Record<string, Record<string, unknown>> = {
    "s-panadol": {
      skuId: "s-panadol",
      baseUnitId: "u-strip",
      packs: [{ unitId: "u-box", factor: "10.000" }],
      version: 0,
    },
  };
  const taken = (list: Row[], name: string, self?: string): Answer | undefined =>
    list.some((r) => r.id !== self && String(r["name"]).toLowerCase() === name.toLowerCase())
      ? {
          status: 400,
          problem: true,
          body: {
            title: "Invalid request",
            status: 400,
            code: "VAL-001",
            errors: [{ field: "name", code: "NAME_TAKEN", message: "This name is already in use" }],
          },
        }
      : undefined;
  /** Each top-level category, then its own, as GET /api/v1/categories lists them. */
  const tree = () => {
    const order = (a: Row, b: Row) => Number(a["sortOrder"]) - Number(b["sortOrder"]);
    const tops = categories.filter((c) => !c["parentId"]).sort(order);
    return tops.flatMap((top) => [
      top,
      ...categories.filter((c) => c["parentId"] === top.id).sort(order),
    ]);
  };
  return (method: string, path: string, data: string | null): Answer | undefined => {
    // CATL-08: a product's image, a multipart upload; the stored file is e2e/pack.png.
    const pictured = /^\/api\/v1\/products\/([^/]+)\/image$/.exec(path)?.[1];
    const withImage = products.find((p) => p.id === pictured);
    if (withImage) {
      withImage.version += 1;
      if (method === "DELETE") {
        withImage["image"] = undefined;
        return { status: 204 };
      }
      const image = {
        url: `${FILES}/pack.png?X-Amz-Expires=300`,
        contentType: "image/png",
        sizeBytes: 13121,
        sha256: "e2e",
      };
      withImage["image"] = image;
      return { status: 200, body: image };
    }
    const body = (data ? JSON.parse(data) : {}) as Record<string, unknown>;
    const name = String(body["name"] ?? "").trim();
    if (path === "/api/v1/categories" && method === "GET") return { status: 200, body: tree() };
    if (path === "/api/v1/categories" && method === "POST") {
      const parentId = body["parentId"] as string | undefined;
      const siblings = categories.filter((c) => c["parentId"] === parentId);
      const refused = taken(siblings, name);
      if (refused) return refused;
      const made: Row = {
        id: `c-${categories.length + 1}`,
        ...body,
        name,
        sortOrder: siblings.length,
        archived: false,
        version: 0,
      };
      categories.push(made);
      return { status: 201, body: made };
    }
    if (path === "/api/v1/categories/order" && method === "PUT") {
      (body["ids"] as string[]).forEach((id, place) => {
        const row = categories.find((c) => c.id === id);
        if (row) Object.assign(row, { sortOrder: place, version: row.version + 1 });
      });
      return { status: 204 };
    }
    const category = /^\/api\/v1\/categories\/([^/]+)$/.exec(path)?.[1];
    if (category && method === "PUT") {
      const at = categories.findIndex((c) => c.id === category);
      const before = categories[at] as Row;
      categories[at] = {
        id: before.id,
        sortOrder: before["sortOrder"],
        ...body,
        name,
        version: before.version + 1,
      };
      return { status: 200, body: categories[at] };
    }
    if (path === "/api/v1/tax-rates" && method === "GET") return { status: 200, body: rates };
    if (path === "/api/v1/products" && method === "GET") {
      return { status: 200, body: { items: products.filter((p) => !p["archived"]), last: true } };
    }
    if (path === "/api/v1/products" && method === "POST") {
      const first = body["sku"] as Record<string, string>;
      const id = `p-${products.length + 1}`;
      const made: Row = {
        id,
        ...body,
        name,
        skus: [
          {
            ...sku(
              `s-${id}`,
              first["skuCode"] ?? "",
              first["variantLabel"] ?? "",
              first["baseUnitId"] ?? "",
            ),
            barcodes: firstBarcode(first["barcode"]),
          },
        ],
        archived: false,
        version: 0,
      };
      products.push(made);
      return { status: 201, body: made };
    }
    const product = /^\/api\/v1\/products\/([^/]+)$/.exec(path)?.[1];
    const found = products.find((p) => p.id === product);
    if (found && method === "GET") return { status: 200, body: found };
    if (found && method === "PUT") {
      Object.assign(found, { nameSi: undefined, nameTa: undefined, brandId: undefined }, body, {
        name,
        version: found.version + 1,
      });
      return { status: 200, body: found };
    }
    const archiving = /^\/api\/v1\/products\/([^/]+)\/(archive|restore)$/.exec(path);
    const toArchive = products.find((p) => p.id === archiving?.[1]);
    if (archiving && toArchive) {
      Object.assign(toArchive, {
        archived: archiving[2] === "archive",
        version: toArchive.version + 1,
      });
      return { status: 200, body: toArchive };
    }
    const skusOf = /^\/api\/v1\/products\/([^/]+)\/skus$/.exec(path)?.[1];
    const parent = products.find((p) => p.id === skusOf);
    if (parent && method === "POST") {
      const added: Row = {
        ...sku(
          `s-${String(body["skuCode"])}`,
          String(body["skuCode"]),
          String(body["variantLabel"] ?? ""),
          String(body["baseUnitId"]),
        ),
        soldByWeight: Boolean(body["soldByWeight"]),
        ...(body["reorderLevel"] ? { reorderLevel: `${String(body["reorderLevel"])}` } : {}),
        barcodes: firstBarcode(body["barcode"]),
      };
      (parent["skus"] as Row[]).push(added);
      return { status: 201, body: added };
    }
    const coded = /^\/api\/v1\/skus\/([^/]+)\/barcodes(?:\/([^/]+))?$/.exec(path);
    const codedSku = products.flatMap((p) => p["skus"] as Row[]).find((s) => s.id === coded?.[1]);
    if (coded && codedSku) {
      const list = (codedSku["barcodes"] as Row[] | undefined) ?? [];
      if (method === "DELETE") {
        codedSku["barcodes"] = list.filter((b) => b["code"] !== coded[2]);
        return { status: 204 };
      }
      // A whole 2D code keeps its GTIN, as the server does (CATL-06).
      const gtin = /^(?:\][A-Za-z]\d)?\(?01\)?(\d{14})/.exec(String(body["code"]));
      const stored = body["type"] === "GS1_DM" && gtin ? { ...body, code: gtin[1] } : body;
      codedSku["barcodes"] = [...list, stored];
      return { status: 201, body: stored };
    }
    const skuId = /^\/api\/v1\/skus\/([^/]+)$/.exec(path)?.[1];
    if (skuId && method === "PUT") {
      for (const p of products) {
        const list = p["skus"] as Row[];
        const at = list.findIndex((x) => x.id === skuId);
        if (at < 0) continue;
        const before = list[at] as Row;
        list[at] = {
          ...before,
          reorderLevel: undefined,
          variantLabel: undefined,
          ...body,
          version: before.version + 1,
        };
        return { status: 200, body: list[at] };
      }
    }
    const packsOf = /^\/api\/v1\/skus\/([^/]+)\/unit-conversions$/.exec(path)?.[1];
    if (packsOf) {
      const owner = products.find((p) => (p["skus"] as Row[]).some((s) => s.id === packsOf));
      const base = (owner?.["skus"] as Row[] | undefined)?.find((s) => s.id === packsOf)?.[
        "baseUnitId"
      ];
      const current = packs[packsOf] ?? { skuId: packsOf, baseUnitId: base, packs: [], version: 0 };
      if (method === "PUT") {
        packs[packsOf] = {
          ...current,
          packs: body["packs"],
          version: Number(current["version"]) + 1,
        };
        return { status: 200, body: packs[packsOf] };
      }
      return { status: 200, body: current };
    }
    if (path === "/api/v1/units" && method === "GET") {
      return {
        status: 200,
        body: [...units].sort((a, b) => String(a["name"]).localeCompare(String(b["name"]))),
      };
    }
    if (path === "/api/v1/units" && method === "POST") {
      const refused = taken(units, name);
      if (refused) return refused;
      const made: Row = {
        id: `u-${units.length + 1}`,
        ...body,
        name,
        archived: false,
        inUse: false,
        version: 0,
      };
      units.push(made);
      return { status: 201, body: made };
    }
    const unit = /^\/api\/v1\/units\/([^/]+)$/.exec(path)?.[1];
    if (unit && method === "PUT") {
      const at = units.findIndex((u) => u.id === unit);
      const before = units[at] as Row;
      units[at] = { ...before, ...body, name, version: before.version + 1 };
      return { status: 200, body: units[at] };
    }
    if (path === "/api/v1/brands" && method === "GET") {
      return {
        status: 200,
        body: [...brands].sort((a, b) => String(a["name"]).localeCompare(String(b["name"]))),
      };
    }
    if (path === "/api/v1/brands" && method === "POST") {
      const refused = taken(brands, name);
      if (refused) return refused;
      const made: Row = { id: `br-${brands.length + 1}`, name, archived: false, version: 0 };
      brands.push(made);
      return { status: 201, body: made };
    }
    const brand = /^\/api\/v1\/brands\/([^/]+)$/.exec(path)?.[1];
    if (brand && method === "PUT") {
      const at = brands.findIndex((b) => b.id === brand);
      const refused = taken(brands, name, brand);
      if (refused) return refused;
      const before = brands[at] as Row;
      brands[at] = { ...before, ...body, name, version: before.version + 1 };
      return { status: 200, body: brands[at] };
    }
    return undefined;
  };
}
