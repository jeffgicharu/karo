import { Link } from "react-router";
import { PageHeader } from "../components/PageHeader";
import { FullPage } from "../layout/Shell";

export function NotFound() {
  return (
    <FullPage>
      <div className="sign-in__card not-found">
        <PageHeader title="Page not found" description="The link may be old, or the address mistyped." />
        <Link to="/" className="button">
          Go to the start
        </Link>
      </div>
    </FullPage>
  );
}
