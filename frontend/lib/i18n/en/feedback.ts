import type { Dict } from "../nl";

// ADR 0032 section 8: keys exactly as in the ADR tables (tests/feedbackWordsParity.test.ts parses 8.1). {n} {max} {limit} are placeholders.
export const feedback: Dict["feedback"] = {
  words: {
    "feedback.group": "Feedback",
    "feedback.title": "Send feedback",
    "feedback.intro": "What stands out, what doesn't work, what could be better? Your feedback arrives as an issue on GitHub for the maker of OpenCoach.",
    "feedback.text": "Your feedback",
    "feedback.counter": "{n}/{max}",
    "feedback.counterSpoken": "{n} of {max} characters",
    "feedback.sends": "Sent along: your username, the page you were on and the app version. Nothing else but what you type or add here.",
    "feedback.screenshot.add": "Add a screenshot",
    "feedback.screenshot.remove": "Remove screenshot",
    "feedback.screenshot.preparing": "Preparing screenshot…",
    "feedback.screenshot.alt": "Your screenshot",
    "feedback.screenshot.warning": "A screenshot can show health data. It does not go to GitHub: only the OpenCoach admin can view it, and it is deleted after 30 days.",
    "feedback.send": "Send",
    "feedback.sending": "Sending…",
    "feedback.sent": "Thanks, your feedback is in.",
    "feedback.again": "Send something else",
    "feedback.error.FEEDBACK_DAILY_LIMIT": "You've sent feedback {limit} times today. You can send more tomorrow.",
    "feedback.error.FEEDBACK_FAILED": "Sending didn't work. Your text is still here; try again later.",
    "feedback.error.FEEDBACK_UNAVAILABLE": "Feedback is not turned on for this server.",
    "feedback.error.PHOTO_INVALID": "I can't read this image. Choose another one.",
  },
  viewWords: {
    "feedback.view.title": "Feedback screenshot",
    "feedback.view.alt": "Screenshot attached to a feedback issue",
    "feedback.view.gone": "This screenshot is gone. Screenshots are deleted after 30 days.",
    "feedback.view.adminOnly": "Only an admin can view this screenshot.",
  },
};
