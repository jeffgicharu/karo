import { Menu, LogOut, X, type LucideIcon } from "lucide-react";
import { useEffect, useState, type ReactNode } from "react";
import { Link, NavLink, Outlet, useLocation, useNavigate } from "react-router";
import { useSignOut } from "../api/session";
import { ThemeToggle } from "../components/ThemeToggle";

export interface NavItem {
  to: string;
  label: string;
  icon: LucideIcon;
  count?: number;
  countLabel?: string;
}

/**
 * The frame around every signed-in page: a skip link, the header, the menu (a sidebar on wide screens, a
 * button-opened list on narrow ones or when zoomed in) and the page itself.
 */
export function Shell({
  home,
  subtitle,
  who,
  nav,
  navLabel,
}: {
  home: string;
  subtitle?: string;
  who: string;
  nav: NavItem[];
  navLabel: string;
}) {
  const [menuOpen, setMenuOpen] = useState(false);
  const location = useLocation();
  const navigate = useNavigate();
  const signOut = useSignOut();
  useEffect(() => setMenuOpen(false), [location.pathname]);
  const simple = nav.length === 0;
  return (
    <div className={simple ? "shell shell--simple" : "shell"}>
      <a className="skip-link" href="#main">
        Skip to main content
      </a>
      <header className="topbar">
        <Link to={home} className="brand">
          Karo
          {subtitle && <span className="brand__school">{subtitle}</span>}
        </Link>
        {!simple && (
          <button
            type="button"
            className="icon-button menu-button"
            aria-expanded={menuOpen}
            aria-controls="primary-nav"
            onClick={() => setMenuOpen((open) => !open)}
          >
            {menuOpen ? <X size={18} aria-hidden="true" /> : <Menu size={18} aria-hidden="true" />}
            Menu
          </button>
        )}
        <div className="topbar__end account account--wide">
          <span className="topbar__who">{who}</span>
          <ThemeToggle />
          <button
            type="button"
            className="icon-button"
            onClick={() => signOut.mutate(undefined, { onSettled: () => navigate("/sign-in") })}
          >
            <LogOut size={18} aria-hidden="true" />
            Sign out
          </button>
        </div>
      </header>
      <div className="body">
        {!simple && (
        <nav id="primary-nav" className="sidenav" aria-label={navLabel} data-open={menuOpen}>
          <ul>
            {nav.map((item) => (
              <li key={item.to}>
                <NavLink to={item.to}>
                  <item.icon size={18} aria-hidden="true" />
                  {item.label}
                  {item.count !== undefined && item.count > 0 && (
                    <span className="sidenav__count">
                      {item.count}
                      <span className="visually-hidden"> {item.countLabel}</span>
                    </span>
                  )}
                </NavLink>
              </li>
            ))}
          </ul>
          {/* On narrow screens the account controls live in the menu, so the header stays one line. */}
          <div className="account account--narrow">
            <span className="topbar__who">Signed in as {who}</span>
            <ThemeToggle />
            <button
              type="button"
              className="icon-button"
              onClick={() => signOut.mutate(undefined, { onSettled: () => navigate("/sign-in") })}
            >
              <LogOut size={18} aria-hidden="true" />
              Sign out
            </button>
          </div>
        </nav>
        )}
        <main id="main" className="page" tabIndex={-1}>
          <div className="page__inner">
            <Outlet />
          </div>
        </main>
      </div>
    </div>
  );
}

export function FullPage({ children }: { children: ReactNode }) {
  return (
    <main id="main" className="sign-in">
      {children}
    </main>
  );
}
