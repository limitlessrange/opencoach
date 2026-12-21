import { Suspense } from "react";
import { LoginForm } from "@/components/auth/LoginForm";
import { titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";

export const generateMetadata = () => titleMeta((t) => t.auth.login.title);

export default function LoginPage() {
  return (
    <Suspense>
      <LoginForm />
    </Suspense>
  );
}
