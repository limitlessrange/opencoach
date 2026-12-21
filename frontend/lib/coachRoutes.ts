/** ADR 0025 section 3: the neutral route vocabulary the coach attaches, mapped to this client's pages. Unknown = null (no button). */
const DATE = /^\d{4}-\d{2}-\d{2}$/;
const ID = /^\d+$/;

export function coachRoutePath(route: string): string | null {
  switch (route) {
    case "today":
      return "/";
    case "food":
      return "/food";
    case "week":
    case "weight": // the weight row lives on Week
      return "/week";
    case "days":
      return "/verloop";
    case "workouts":
      return "/workouts";
    case "journal":
      return "/journal";
    case "strength":
      return "/workouts/strength";
    case "settings:coach":
      return "/settings/coach";
  }
  const [head, arg] = [route.slice(0, route.indexOf(":")), route.slice(route.indexOf(":") + 1)];
  if (head === "food" && DATE.test(arg)) return `/food?date=${arg}`;
  if (head === "workout" && ID.test(arg)) return `/workouts/${arg}`;
  return null;
}
