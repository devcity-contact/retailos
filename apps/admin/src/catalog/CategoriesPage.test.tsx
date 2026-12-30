// A-22 Categories & brands in the DOM with the app's real routes (CATL-01), against a fake server.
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
import { moved } from "./api";

type Row = Record<string, unknown>;

const server = vi.hoisted(() => ({
  categories: [] as Row[],
  brands: [] as Row[],
  sent: [] as { method: string; path: string; ifMatch: string | null; body: unknown }[],
}));

vi.mock("../auth/api", () => {
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  const nameTaken = () =>
    new Response(
      JSON.stringify({
        title: "Invalid request",
        status: 400,
        code: "VAL-001",
        errors: [{ field: "name", code: "NAME_TAKEN", message: "This name is already in use" }],
      }),
      { status: 400, headers: { "content-type": "application/problem+json" } },
    );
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
    const categoryId = /^\/api\/v1\/categories\/([^/]+)$/.exec(path)?.[1];
    const brandId = /^\/api\/v1\/brands\/([^/]+)$/.exec(path)?.[1];
    if (path === "/api/v1/categories/order" && request.method === "PUT") {
      const ids = (body?.["ids"] as string[]) ?? [];
      ids.forEach((id, place) => {
        const row = server.categories.find((c) => c["id"] === id);
        if (row) row["sortOrder"] = place;
      });
      server.categories.sort((a, b) => Number(a["sortOrder"]) - Number(b["sortOrder"]));
      return new Response(null, { status: 204 });
    }
    if (categoryId && request.method === "PUT") {
      const at = server.categories.findIndex((c) => c["id"] === categoryId);
      server.categories[at] = {
        ...server.categories[at],
        parentId: undefined,
        colour: undefined,
        ...body,
        version: Number(server.categories[at]?.["version"]) + 1,
      };
      return json(server.categories[at]);
    }
    if (brandId && request.method === "PUT") {
      const at = server.brands.findIndex((b) => b["id"] === brandId);
      server.brands[at] = {
        ...server.brands[at],
        ...body,
        version: Number(server.brands[at]?.["version"]) + 1,
      };
      return json(server.brands[at]);
    }
    switch (`${request.method} ${path}`) {
      case "GET /api/v1/categories":
        return json(server.categories);
      case "POST /api/v1/categories": {
        const made = {
          id: `c-${server.categories.length + 1}`,
          version: 0,
          archived: false,
          sortOrder: 9,
          ...body,
        };
        server.categories.push(made);
        return json(made, 201);
      }
      case "GET /api/v1/brands":
        return json(server.brands);
      case "POST /api/v1/brands": {
        const name = String(body?.["name"] ?? "");
        if (server.brands.some((b) => String(b["name"]).toLowerCase() === name.toLowerCase())) {
          return nameTaken();
        }
        const made = { id: `b-${server.brands.length + 1}`, version: 0, archived: false, name };
        server.brands.push(made);
        return json(made, 201);
      }
      default:
        return new Response("not found", { status: 404 });
    }
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  server.categories = [
    {
      id: "pharmacy",
      name: "Pharmacy",
      sortOrder: 0,
      colour: "#3772FF",
      archived: false,
      version: 2,
    },
    {
      id: "pain",
      parentId: "pharmacy",
      name: "Pain relief",
      sortOrder: 0,
      archived: false,
      version: 0,
    },
    {
      id: "vitamins",
      parentId: "pharmacy",
      name: "Vitamins",
      sortOrder: 1,
      archived: false,
      version: 0,
    },
    {
      id: "grocery",
      name: "Grocery",
      sortOrder: 1,
      colour: "#15803D",
      archived: false,
      version: 0,
    },
    { id: "toys", name: "Toys", sortOrder: 2, archived: true, version: 1 },
  ];
  server.brands = [
    { id: "anchor", name: "Anchor", archived: false, version: 0 },
    { id: "panadol", name: "Panadol", archived: false, version: 3 },
    { id: "old", name: "Old Brand", archived: true, version: 1 },
  ];
  server.sent = [];
});

async function renderPage(profile: Profile = ownerProfile) {
  const auth = fakeAuth({ status: "signedIn", profile });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: ["/products/categories"] }),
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

const sent = (method: string, path: string) =>
  server.sent.filter((r) => r.method === method && r.path === path);

const categoriesCard = () => screen.findByRole("region", { name: "Categories" });

describe("A-22 categories", () => {
  it("lists the top level in the register's order, the first one open, and archived ones apart", async () => {
    await renderPage();

    const first = await screen.findByRole("button", { name: /^Pharmacy/ });
    expect(first).toHaveAttribute("aria-pressed", "true");
    expect(within(first).getByText("2 subcategories")).toBeInTheDocument();
    expect(screen.getByLabelText("Name")).toHaveValue("Pharmacy");
    expect(screen.getByRole("radio", { name: "Blue" })).toBeChecked();
    const subs = screen.getByRole("list", { name: "Subcategories" });
    expect(
      within(subs)
        .getAllByRole("button")
        .map((b) => b.textContent),
    ).toContain("Pain relief");
    const preview = screen.getByRole("list", { name: "Register preview" });
    expect(
      within(preview)
        .getAllByRole("listitem")
        .map((li) => li.textContent),
    ).toEqual(["All", "Pharmacy", "Grocery"]);
    const archived = screen.getByRole("region", { name: "Archived" });
    expect(within(archived).getByText("Toys")).toBeInTheDocument();
    // A category with subcategories can neither be archived nor go under another.
    expect(screen.getByRole("button", { name: "Archive" })).toBeDisabled();
    expect(screen.getByLabelText("Where it goes")).toBeDisabled();
  });

  it("adds a category with its colour", async () => {
    const user = userEvent.setup();
    await renderPage();

    await user.click(within(await categoriesCard()).getByRole("button", { name: "Add category" }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText("Name"), "Dairy");
    await user.click(within(dialog).getByRole("radio", { name: "Teal" }));
    await user.click(within(dialog).getByRole("button", { name: "Add category" }));

    await waitFor(() => expect(sent("POST", "/api/v1/categories")).toHaveLength(1));
    expect(sent("POST", "/api/v1/categories")[0]?.body).toEqual({
      name: "Dairy",
      colour: "#0F8B8D",
    });
    expect(await screen.findByText("Dairy added")).toBeInTheDocument();
  });

  it("moves a category down, saving the new order of its siblings", async () => {
    const user = userEvent.setup();
    await renderPage();

    expect(await screen.findByRole("button", { name: "Move Pharmacy up" })).toBeDisabled();
    await user.click(screen.getByRole("button", { name: "Move Pharmacy down" }));

    await waitFor(() => expect(sent("PUT", "/api/v1/categories/order")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/categories/order")[0]?.body).toEqual({
      ids: ["grocery", "pharmacy"],
    });
  });

  it("renames and archives a subcategory from the version read", async () => {
    const user = userEvent.setup();
    await renderPage();

    await user.click(await screen.findByRole("button", { name: "Vitamins" }));
    const name = await screen.findByLabelText("Name");
    expect(screen.getByLabelText("Where it goes")).toHaveValue("pharmacy");
    await user.clear(name);
    await user.type(name, "Vitamins & supplements");
    await user.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => expect(sent("PUT", "/api/v1/categories/vitamins")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/categories/vitamins")[0]).toMatchObject({
      ifMatch: '"0"',
      body: { name: "Vitamins & supplements", parentId: "pharmacy", archived: false },
    });

    await user.click(await screen.findByRole("button", { name: "Archive" }));
    await waitFor(() => expect(sent("PUT", "/api/v1/categories/vitamins")).toHaveLength(2));
    expect(sent("PUT", "/api/v1/categories/vitamins")[1]).toMatchObject({
      ifMatch: '"1"',
      body: { archived: true },
    });
  });

  it("only shows the tree to someone who edits prices", async () => {
    await renderPage(profileWith("price.edit"));

    expect(await screen.findByRole("button", { name: /^Pharmacy/ })).toBeInTheDocument();
    expect(
      screen.getByText("Only someone who edits the catalog can change categories."),
    ).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add category" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Move/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Restore" })).not.toBeInTheDocument();
  });
});

describe("A-22 brands", () => {
  async function openBrands() {
    const user = userEvent.setup();
    await renderPage();
    await user.click(await screen.findByRole("tab", { name: "Brands" }));
    return user;
  }

  it("lists the brands, archived ones last, and finds one by name", async () => {
    const user = await openBrands();

    expect(await screen.findByRole("region", { name: "Brands · 2" })).toBeInTheDocument();
    const list = screen.getByRole("list", { name: "Brands" });
    expect(
      within(list)
        .getAllByRole("listitem")
        .map((li) => li.firstChild?.textContent),
    ).toEqual(["Anchor", "Panadol", "Old BrandArchived"]);
    await user.type(screen.getByLabelText("Search brands"), "pana");
    expect(within(list).getAllByRole("listitem")).toHaveLength(1);
  });

  it("adds a brand, showing the server's refusal of a name in use", async () => {
    const user = await openBrands();

    await user.click(await screen.findByRole("button", { name: "Add brand" }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText("Name"), "anchor");
    await user.click(within(dialog).getByRole("button", { name: "Add brand" }));
    expect(await within(dialog).findByText("This name is already in use")).toBeInTheDocument();

    await user.clear(within(dialog).getByLabelText("Name"));
    await user.type(within(dialog).getByLabelText("Name"), "Maliban");
    await user.click(within(dialog).getByRole("button", { name: "Add brand" }));
    expect(await screen.findByText("Maliban added")).toBeInTheDocument();
  });

  it("archives and restores a brand from the version read", async () => {
    const user = await openBrands();

    const panadol = (await screen.findByText("Panadol")).closest("li") as HTMLElement;
    await user.click(within(panadol).getByRole("button", { name: "Archive" }));
    await waitFor(() => expect(sent("PUT", "/api/v1/brands/panadol")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/brands/panadol")[0]).toMatchObject({
      ifMatch: '"3"',
      body: { name: "Panadol", archived: true },
    });

    const old = screen.getByText("Old Brand").closest("li") as HTMLElement;
    await user.click(within(old).getByRole("button", { name: "Restore" }));
    await waitFor(() => expect(sent("PUT", "/api/v1/brands/old")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/brands/old")[0]?.body).toEqual({
      name: "Old Brand",
      archived: false,
    });
  });
});

describe("moved", () => {
  it("moves one id by a place and leaves the ends alone", () => {
    expect(moved(["a", "b", "c"], "a", 1)).toEqual(["b", "a", "c"]);
    expect(moved(["a", "b", "c"], "c", -1)).toEqual(["a", "c", "b"]);
    expect(moved(["a", "b", "c"], "a", -1)).toEqual(["a", "b", "c"]);
  });
});
