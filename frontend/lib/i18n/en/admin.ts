import type { Dict } from "../nl";

export const admin: Dict["admin"] = {
  users: {
    title: "Users",
    col: {
      username: "Username",
      role: "Role",
      created: "Created",
      status: "Status",
      garmin: "Garmin key",
      lastSync: "Last sync",
    },
    role: { ADMIN: "Admin", USER: "User" },
    status: { active: "Active", disabled: "Disabled" },
    garmin: { linked: "Linked", none: "Not linked" },
    lastSyncNever: "Never",
    mustChangeBadge: "Has not changed the initial password yet",
    add: {
      title: "Add user",
      password: "Initial password",
      usernameHint: "3-40 characters: lowercase letters, digits and . _ -",
      submit: "Create",
      done: (name: string) => `Give ${name} the initial password. They choose their own at first login.`,
    },
    disable: "Disable",
    enable: "Enable",
    disableConfirm: (name: string) => `${name} can no longer log in and is not synced.`,
    delete: "Delete",
    deleteConfirm: (name: string) => `Deletes ${name} and ALL their data. This cannot be undone.`,
    resetPassword: "New initial password",
    resetPasswordDone: (name: string) => `${name} is logged out everywhere and chooses their own password at next login.`,
    extra: {
      you: "you",
      cancel: "Cancel",
      actions: "Actions",
      empty: "There are no users yet.",
    },
  },
  err: {
    INVALID_USERNAME: "Use 3-40 characters: lowercase letters, digits and . _ -",
    USERNAME_TAKEN: "That username already exists.",
    INVALID_USER: "Check the details and try again.",
    CANNOT_CHANGE_SELF: "You can't do this to your own account.",
    LAST_ADMIN: "At least one active admin must remain.",
    OWNER_PROTECTED: "The owner of this server can't be disabled or deleted.",
    USER_NOT_FOUND: "This user no longer exists.",
    ADMIN_REQUIRED: "Only an admin can do this.",
    PASSWORD_UNCHANGED: "Choose a different password from your current one.",
  },
  password: {
    title: "Choose a new password",
    intro: "Your password was set by the admin. Choose your own now.",
    current: "Initial password",
    new: "New password",
    repeat: "Repeat new password",
    mismatch: "The two new passwords do not match.",
    wrongInitial: "The initial password is wrong.",
  },
  // ADR 0046 section 5 "Words": copied verbatim; {date}, {n} and {version} are filled in by the page.
  security: {
    title: "Security",
    intro:
      "What this server can see about its own safety, and what you can do. What it cannot see is not here, such as whether its disk is encrypted: see deploy/README.md, the part \"Encrypt the server's disk\".",
    state: { ok: "OK", act: "Needs action", unknown: "Unknown", notAvailable: "Not in OpenCoach yet" },
    unknownState: "This version of the app does not know this answer from the server yet. Update the app.",
    https: {
      title: "Connection",
      ok: "Your connection to this server is encrypted (https).",
      act: "Your connection to this server is not encrypted: anyone on the same network can read your password and data. Put a reverse proxy with https in front of it and then use the address with https://. See deploy/README.md, the part \"One-time setup\", step 2.",
      unknown: "You are opening OpenCoach on the server itself. Whether others reach it over https cannot be seen here.",
    },
    loginRole: {
      title: "Rights in the database",
      ok: "The server uses a database role of its own that may only read and write data.",
      act: "The server runs with the rights of the database's owner. Start it with the OpenCoach image, without a start command of your own. See deploy/README.md, the part \"The app's rights in the database\".",
      unknown: "The server could not check its own rights in the database. See deploy/README.md, the part \"The app's rights in the database\".",
    },
    backup: {
      title: "Backup",
      ok: "The last encrypted backup is from {date}, as reported by backup.sh. Whether that file and your recovery key still exist, the server cannot see.",
      act: "The last encrypted backup is from {date}, more than two days ago. Check that backup.sh still runs every night. See deploy/README.md, the part \"Backups\".",
      unknown: "This server has not been told of an encrypted backup yet. Are you not making backups yet, or using an older backup.sh that does not report it? See deploy/README.md, the part \"Backups\".",
    },
    secondFactor: {
      title: "Second sign-in step",
      notAvailable: "OpenCoach has no second sign-in step yet. Admins on this server: {n}. They sign in with a password only: give each a long password used nowhere else, and make no more admins than needed.",
    },
    version: {
      title: "Version",
      text: "{version}. The server does not check for a newer one by itself. To update: see deploy/README.md, the part \"Day to day\".",
    },
  },
};
