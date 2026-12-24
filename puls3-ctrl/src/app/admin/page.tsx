import AdminClient from "@/components/AdminClient";
import { AuthGate } from "@/components/AuthGate";

export default function AdminPage() {
  return (
    <AuthGate>
      <AdminClient />
    </AuthGate>
  );
}
