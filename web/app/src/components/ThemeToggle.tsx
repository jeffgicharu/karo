import { Moon, Sun } from "lucide-react";
import { useEffect, useState } from "react";

function currentTheme(): "light" | "dark" {
  try {
    const saved = localStorage.getItem("karo-theme");
    if (saved === "light" || saved === "dark") return saved;
  } catch {
    /* Storage unavailable: fall through to the page and the system. */
  }
  const set = document.documentElement.dataset.theme;
  if (set === "light" || set === "dark") return set;
  return window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
}

/** Switches between the light and dark book, and remembers the choice for the site too. */
export function ThemeToggle() {
  const [theme, setTheme] = useState<"light" | "dark">(currentTheme);
  useEffect(() => {
    document.documentElement.dataset.theme = theme;
  }, [theme]);
  // Every toggle on the page follows the page's theme, so their pressed state always agrees.
  useEffect(() => {
    const observer = new MutationObserver(() => {
      const set = document.documentElement.dataset.theme;
      if (set === "light" || set === "dark") setTheme(set);
    });
    observer.observe(document.documentElement, { attributes: true, attributeFilter: ["data-theme"] });
    return () => observer.disconnect();
  }, []);
  const dark = theme === "dark";
  return (
    <button
      type="button"
      className="icon-button theme-toggle"
      aria-pressed={dark}
      onClick={() => {
        const next = dark ? "light" : "dark";
        setTheme(next);
        try {
          localStorage.setItem("karo-theme", next);
        } catch {
          /* Private browsing: the choice lasts for this page only. */
        }
      }}
    >
      {dark ? <Moon size={18} aria-hidden="true" /> : <Sun size={18} aria-hidden="true" />}
      <span className="theme-toggle__label">Dark theme</span>
    </button>
  );
}
