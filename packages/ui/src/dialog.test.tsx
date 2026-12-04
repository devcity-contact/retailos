import { render, screen } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { expect, it } from "vitest";
import { Button } from "./button";
import { Dialog, DialogClose, DialogContent, DialogTrigger } from "./dialog";
import { Sheet, SheetContent, SheetTrigger } from "./sheet";

function AdjustStock() {
  return (
    <Dialog>
      <DialogTrigger asChild>
        <Button>Adjust</Button>
      </DialogTrigger>
      <DialogContent title="Adjust stock" description="Basmati rice 5 kg">
        <input aria-label="New quantity" />
        <DialogClose asChild>
          <Button>Cancel</Button>
        </DialogClose>
      </DialogContent>
    </Dialog>
  );
}

it("opens with its title and description, and a translated Close button", async () => {
  render(<AdjustStock />);
  await userEvent.click(screen.getByRole("button", { name: "Adjust" }));

  const dialog = screen.getByRole("dialog", { name: "Adjust stock" });
  expect(dialog).toHaveAccessibleDescription("Basmati rice 5 kg");
  expect(screen.getByRole("button", { name: "Close" })).toBeInTheDocument();
  expect(dialog).toContainElement(document.activeElement as HTMLElement);
});

it("closes with Esc and gives focus back to the button that opened it", async () => {
  render(<AdjustStock />);
  const trigger = screen.getByRole("button", { name: "Adjust" });
  await userEvent.click(trigger);
  await userEvent.keyboard("{Escape}");

  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  expect(trigger).toHaveFocus();
});

it("closes from a DialogClose button inside", async () => {
  render(<AdjustStock />);
  await userEvent.click(screen.getByRole("button", { name: "Adjust" }));
  await userEvent.click(screen.getByRole("button", { name: "Cancel" }));
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
});

it("a Sheet is a dialog too, named by its title even when the title is hidden", async () => {
  render(
    <Sheet>
      <SheetTrigger>Menu</SheetTrigger>
      <SheetContent title="Main navigation">
        <a href="/">Dashboard</a>
      </SheetContent>
    </Sheet>,
  );
  await userEvent.click(screen.getByRole("button", { name: "Menu" }));
  expect(screen.getByRole("dialog", { name: "Main navigation" })).toBeInTheDocument();
  await userEvent.keyboard("{Escape}");
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
});
