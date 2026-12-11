import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

/**
 * Types a model name into the Taalmodel form the way a user does: a key first (Gemini cannot list without one), the Model
 * row, then "Ander model…" and the free-text field. The test's routes must answer `POST /api/coach/connection/models`.
 */
export async function typeModel(name: string) {
  if (screen.queryByText("Er staat een sleutel. Leeg laten = houden.") === null) await userEvent.type(screen.getByLabelText("API-sleutel"), "k");
  await userEvent.click(screen.getByRole("button", { name: "Model" }));
  await userEvent.click(await screen.findByRole("option", { name: "Ander model…" }));
  await userEvent.type(await screen.findByRole("textbox", { name: "Model" }), name);
}
