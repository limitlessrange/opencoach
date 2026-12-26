import type { Dict } from "../nl";

export const account: Dict["account"] = {
  password: "Your password",
  wrongPassword: "The password is wrong.",
  tooMany: "Too many attempts. Try again in {n} minutes.",
  tooManyOne: "Too many attempts. Try again in 1 minute.",
  unreachable: "Cannot reach the server. Try again in a moment.",
  failed: "Something went wrong. Try again in a moment.",
  oldServer: "Your server does not know this yet. Update it first.",
  export: {
    title: "Download your data",
    intro:
      "You get one zip file with your data on this server: measurements, workouts, journal, food, chats with your coach and settings. Your workout files from Garmin are in it too.",
    note: "Not in the file: passwords, keys and the devices you are logged in on. Everything about your health is in it: keep it in a safe place.",
    submit: "Download",
    started: "The download has started. Your browser shows when it is done.",
    fetching: "Downloading. Keep this page open.",
    ready: "Your file is ready.",
    failed: "The download did not work. Try again.",
  },
  err: {
    EXPORT_BUSY: "A download is already running. Wait until it is done.",
    EXPORT_LIMIT: "You can download five times in 24 hours. Try again later.",
  },
  delete: {
    title: "Delete account",
    intro:
      "Your account and all your data on this server are deleted at once: measurements, workouts, journal, food, chats with your coach and settings. What Garmin holds stays there.",
    backups: "Older backups of the server still hold your data. The admin decides how long they are kept.",
    feedback: "Feedback you sent may be on GitHub and stays there.",
    downloadFirst: "Download your data first",
    submit: "Delete account",
    confirm: "Deletes your account and ALL your data. This cannot be undone.",
    confirmVerb: "Delete",
    done: "Your account has been deleted.",
    owner: "You are the owner of this server. That account cannot be deleted.",
    lastAdmin: "You are the only admin. Make someone else an admin first.",
  },
};
