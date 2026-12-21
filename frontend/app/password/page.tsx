import { Suspense } from "react";
import { PasswordForm } from "@/components/auth/PasswordForm";
import { titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";

export const generateMetadata = () => titleMeta((t) => t.admin.password.title);

export default function PasswordPage() {
  return (
    <Suspense>
      <PasswordForm />
    </Suspense>
  );
}
