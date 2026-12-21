import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { BodyLog } from "@/components/home/BodyLog";
import type { Body } from "@/lib/api";
import { body, bodyEmpty } from "../fixtures/home";

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
afterEach(() => vi.unstubAllGlobals());

function openPicker(container: HTMLElement, id: string) {
  fireEvent.click(container.querySelector(`[data-list-part="${id}"]`)!);
}

describe("BodyLog", () => {
  it("PUTs the rating, shows it at once, and hands the returned Body to onChanged", async () => {
    const returned: Body = { ...bodyEmpty, today: [{ part: "lower-back", kind: "PAIN", severity: "BAD", answer: null, ratingTagActivityId: null, answerTagActivityId: null, updatedAt: "x" }] };
    let release!: (r: Response) => void;
    const fetchMock = vi.fn().mockReturnValue(new Promise<Response>((r) => (release = r)));
    vi.stubGlobal("fetch", fetchMock);
    const onChanged = vi.fn();
    const { container } = render(<BodyLog body={bodyEmpty} onChanged={onChanged} />);
    openPicker(container, "lower-back");
    fireEvent.click(screen.getByRole("radio", { name: "Pain" }));
    fireEvent.click(screen.getByRole("radio", { name: "Bad" }));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(screen.getByRole("button", { name: /Saving/ })).toBeDisabled();
    const mark = () => container.querySelector('.bm-zoom [data-part="lower-back"]');
    expect(mark()?.getAttribute("data-kind")).toBe("pain"); // optimistic
    expect(fetchMock).toHaveBeenCalledWith("/api/body/today/lower-back", expect.objectContaining({ method: "PUT", body: JSON.stringify({ kind: "PAIN", severity: "BAD", tagActivityId: null }) }));

    release(json(returned));
    await waitFor(() => expect(onChanged).toHaveBeenCalledWith(returned));
    await waitFor(() => expect(screen.queryByRole("group", { name: /lower back/i })).not.toBeInTheDocument());
  });

  it("on failure takes the mark back, keeps the picker and selection, shows the error, and a retry works", async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ code: "X" }, 500)).mockResolvedValueOnce(json(bodyEmpty));
    vi.stubGlobal("fetch", fetchMock);
    const onChanged = vi.fn();
    const { container } = render(<BodyLog body={bodyEmpty} onChanged={onChanged} />);
    openPicker(container, "lower-back");
    fireEvent.click(screen.getByRole("radio", { name: "Stiff" }));
    fireEvent.click(screen.getByRole("radio", { name: "Mild" }));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Could not save it, something went wrong on our side. Your choice is kept; try again.");
    expect(onChanged).not.toHaveBeenCalled();
    expect(screen.getByRole("radio", { name: "Stiff" })).toBeChecked();
    expect(container.querySelector('.bm-zoom [data-part="lower-back"]')?.getAttribute("data-kind")).toBeNull();

    fireEvent.click(screen.getByRole("button", { name: "Try again" }));
    await waitFor(() => expect(onChanged).toHaveBeenCalledWith(bodyEmpty));
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("shows a network failure as the ApiError message", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("down")));
    const { container } = render(<BodyLog body={bodyEmpty} onChanged={vi.fn()} />);
    openPicker(container, "abs");
    fireEvent.click(screen.getByRole("radio", { name: "Sore" }));
    fireEvent.click(screen.getByRole("radio", { name: "Mild" }));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Cannot reach the backend right now. Your choice is kept; try again.");
    expect(alert).not.toHaveTextContent("Network error");
  });

  it("treats DELETE 404 NO_BODY_ENTRY as a stale page: no error, the picker closes, and the parent re-reads", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(json({ code: "NO_BODY_ENTRY" }, 404)));
    const onStale = vi.fn();
    const onChanged = vi.fn();
    const { container } = render(<BodyLog body={body} onChanged={onChanged} onStale={onStale} />);
    openPicker(container, "gastrocnemius-left");
    fireEvent.click(screen.getByRole("button", { name: "Not any more" }));
    await waitFor(() => expect(onStale).toHaveBeenCalledTimes(1));
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(screen.queryByRole("group", { name: /calf/i })).not.toBeInTheDocument();
    expect(onChanged).not.toHaveBeenCalled();
  });

  it("another 404 stays an ordinary error", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(json({ code: "OTHER" }, 404)));
    const onStale = vi.fn();
    const { container } = render(<BodyLog body={body} onChanged={vi.fn()} onStale={onStale} />);
    openPicker(container, "gastrocnemius-left");
    fireEvent.click(screen.getByRole("button", { name: "Not any more" }));
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(onStale).not.toHaveBeenCalled();
  });

  it("clears today's rating with DELETE", async () => {
    const fetchMock = vi.fn().mockResolvedValue(json(bodyEmpty));
    vi.stubGlobal("fetch", fetchMock);
    const onChanged = vi.fn();
    const { container } = render(<BodyLog body={body} onChanged={onChanged} />);
    openPicker(container, "gastrocnemius-left");
    fireEvent.click(screen.getByRole("button", { name: "Not any more" }));
    await waitFor(() => expect(onChanged).toHaveBeenCalledWith(bodyEmpty));
    expect(fetchMock).toHaveBeenCalledWith("/api/body/today/gastrocnemius-left", expect.objectContaining({ method: "DELETE" }));
  });

  it("keeps the tag of an existing rating when it is re-rated", async () => {
    const fetchMock = vi.fn().mockResolvedValue(json(body));
    vi.stubGlobal("fetch", fetchMock);
    const tagged: Body = { ...body, today: [{ ...body.today[0], ratingTagActivityId: 1234567890 }] };
    const { container } = render(<BodyLog body={tagged} onChanged={vi.fn()} />);
    openPicker(container, "gastrocnemius-left");
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    expect(JSON.parse(fetchMock.mock.calls[0][1].body).tagActivityId).toBe(1234567890);
  });
});
