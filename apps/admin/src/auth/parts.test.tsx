// Where e-mails go on this computer (ADMA-03): the Mailpit note shows for a local backend only.
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { LocalMailbox, isLocalBackend } from "./parts";

describe("the local mailbox note", () => {
  it.each([
    ["http://localhost:8080", true],
    ["http://127.0.0.1:8080", true],
    ["http://[::1]:8080", true],
    ["https://api.staging.retailos.lk", false],
    ["https://api.retailos.lk", false],
    ["not a url", false],
  ])("counts %s as local: %s", (api, local) => {
    expect(isLocalBackend(api)).toBe(local);
  });

  it("says the e-mail is in Mailpit, with a link to it, on a local backend", () => {
    render(<LocalMailbox api="http://localhost:8080" />);
    expect(screen.getByRole("status")).toHaveTextContent("caught by Mailpit");
    expect(screen.getByRole("link", { name: "Open Mailpit" })).toHaveAttribute(
      "href",
      "http://localhost:8025",
    );
  });

  it("shows nothing on staging or production", () => {
    const { container } = render(<LocalMailbox api="https://api.retailos.lk" />);
    expect(container).toBeEmptyDOMElement();
  });
});
