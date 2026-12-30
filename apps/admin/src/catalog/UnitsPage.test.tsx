// A-24 Units in the DOM with the app's real routes (CATL-02), against a fake server.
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
  units: [] as Row[],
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
    const unitId = /^\/api\/v1\/units\/([^/]+)$/.exec(path)?.[1];
    if (unitId && request.method === "PUT") {
      const at = server.units.findIndex((u) => u["id"] === unitId);
      server.units[at] = {
        ...server.units[at],
        ...body,
        version: Number(server.units[at]?.["version"]) + 1,
      };
      return json(server.units[at]);
    }
    switch (`${request.method} ${path}`) {
      case "GET /api/v1/units":
        return json(server.units);
      case "POST /api/v1/units": {
        const made = { id: "u-new", archived: false, inUse: false, version: 0, ...body };
        server.units.push(made);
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
  server.units = [
    {
      id: "box",
      name: "Box",
      symbol: "box",
      decimals: 0,
      archived: false,
      inUse: false,
      version: 0,
    },
    {
      id: "kg",
      name: "Kilogram",
      symbol: "kg",
      decimals: 3,
      archived: false,
      inUse: false,
      version: 1,
    },
    {
      id: "strip",
      name: "Strip",
      symbol: "str",
      decimals: 0,
      archived: false,
      inUse: true,
      version: 2,
    },
    {
      id: "old",
      name: "Tin",
      symbol: "tin",
      decimals: 0,
      archived: true,
      inUse: false,
      version: 1,
    },
  ];
  server.sent = [];
});

async function renderPage(profile: Profile = ownerProfile) {
  const auth = fakeAuth({ status: "signedIn", profile });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: ["/products/units"] }),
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

/** The unit's row in the list, by the name it starts with. */
const rowOf = async (name: string) => {
  const rows = within(await screen.findByRole("list", { name: "Units" })).getAllByRole("listitem");
  return rows.find((row) => row.textContent?.startsWith(name)) as HTMLElement;
};

describe("A-24 units", () => {
  it("lists the units with how each is counted, archived ones last", async () => {
    await renderPage();

    const list = await screen.findByRole("list", { name: "Units" });
    const rows = within(list).getAllByRole("listitem");
    expect(rows.map((li) => li.textContent)).toEqual([
      expect.stringContaining("Box"),
      expect.stringContaining("Kilogram"),
      expect.stringContaining("Strip"),
      expect.stringContaining("Tin"),
    ]);
    expect(
      within(rows[1] as HTMLElement).getByText("Up to 3 decimals (1.250)"),
    ).toBeInTheDocument();
    expect(within(rows[2] as HTMLElement).getByText("In use")).toBeInTheDocument();
    expect(within(rows[3] as HTMLElement).getByText("Archived")).toBeInTheDocument();
  });

  it("adds a unit counted in decimals", async () => {
    const user = userEvent.setup();
    await renderPage();

    await user.click(await screen.findByRole("button", { name: "Add unit" }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText("Name"), "Litre");
    await user.type(within(dialog).getByLabelText("Symbol"), "L");
    await user.selectOptions(
      within(dialog).getByLabelText("How it's counted"),
      "Up to 3 decimals (1.250)",
    );
    await user.click(within(dialog).getByRole("button", { name: "Add unit" }));

    await waitFor(() => expect(sent("POST", "/api/v1/units")).toHaveLength(1));
    expect(sent("POST", "/api/v1/units")[0]?.body).toEqual({
      name: "Litre",
      symbol: "L",
      decimals: 3,
    });
    expect(await screen.findByText("Litre added")).toBeInTheDocument();
  });

  it("renames a unit stock is kept in, keeping how it's counted", async () => {
    const user = userEvent.setup();
    await renderPage();

    await user.click(await screen.findByRole("button", { name: "Change Strip" }));
    const dialog = await screen.findByRole("dialog");
    expect(within(dialog).getByLabelText("How it's counted")).toBeDisabled();
    expect(
      within(dialog).getByText("Stock is kept in this unit, so how it's counted can't change."),
    ).toBeInTheDocument();
    const name = within(dialog).getByLabelText("Name");
    await user.clear(name);
    await user.type(name, "Strip of 10");
    await user.click(within(dialog).getByRole("button", { name: "Save" }));

    await waitFor(() => expect(sent("PUT", "/api/v1/units/strip")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/units/strip")[0]).toMatchObject({
      ifMatch: '"2"',
      body: { name: "Strip of 10", symbol: "str", decimals: 0, archived: false },
    });
  });

  it("archives and restores units from the version read", async () => {
    const user = userEvent.setup();
    await renderPage();

    await user.click(within(await rowOf("Box")).getByRole("button", { name: "Archive" }));
    await waitFor(() => expect(sent("PUT", "/api/v1/units/box")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/units/box")[0]).toMatchObject({
      ifMatch: '"0"',
      body: { archived: true, decimals: 0 },
    });

    await user.click(within(await rowOf("Tin")).getByRole("button", { name: "Restore" }));
    await waitFor(() => expect(sent("PUT", "/api/v1/units/old")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/units/old")[0]?.body).toMatchObject({ archived: false });
  });

  it("is read-only for someone who receives stock", async () => {
    await renderPage(profileWith("stock.receive"));

    expect(await screen.findByRole("list", { name: "Units" })).toBeInTheDocument();
    expect(
      screen.getByText("Only someone who edits the catalog can change units."),
    ).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add unit" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Archive" })).not.toBeInTheDocument();
  });
});
