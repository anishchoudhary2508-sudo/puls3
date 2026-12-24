import { AuthGate } from "@/components/AuthGate";
import DashboardClient from "@/components/DashboardClient";

export default function HomePage() {
  return (
    <AuthGate>
      <DashboardClient />
    </AuthGate>
  );
}
