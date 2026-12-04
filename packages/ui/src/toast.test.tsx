import { render, screen } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { expect, it, vi } from "vitest";
import { ToastProvider, useToast, type ToastOptions } from "./toast";

function Trigger({ options }: { options: ToastOptions }) {
  const toast = useToast();
  return <button onClick={() => toast(options)}>Show</button>;
}

it("shows a toast in a labelled region, reachable with Alt+N", async () => {
  render(
    <ToastProvider>
      <Trigger options={{ title: "Product saved" }} />
    </ToastProvider>,
  );
  await userEvent.click(screen.getByRole("button", { name: "Show" }));

  expect(screen.getByRole("region", { name: /Notifications \(alt\+N\)/ })).toBeInTheDocument();
  expect(screen.getAllByText("Product saved").length).toBeGreaterThan(0);
});

it("runs its action, such as Undo", async () => {
  const undo = vi.fn();
  render(
    <ToastProvider>
      <Trigger
        options={{
          title: "Line removed",
          action: { label: "Undo", altText: "Undo removing the line", onClick: undo },
        }}
      />
    </ToastProvider>,
  );
  await userEvent.click(screen.getByRole("button", { name: "Show" }));
  await userEvent.click(screen.getByRole("button", { name: "Undo" }));
  expect(undo).toHaveBeenCalledOnce();
});

it("needs a ToastProvider", () => {
  vi.spyOn(console, "error").mockImplementation(() => undefined);
  expect(() => render(<Trigger options={{ title: "x" }} />)).toThrow(/ToastProvider/);
});
