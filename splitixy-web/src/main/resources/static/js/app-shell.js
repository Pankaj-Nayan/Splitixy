/* Mobile navigation drawer: open/close, Escape, scrim click, focus handling. */
document.addEventListener("DOMContentLoaded", () => {
    const sidebar = document.getElementById("app-sidebar");
    const opener = document.querySelector("[data-sidebar-open]");
    const scrim = document.querySelector(".sidebar-scrim");
    if (!sidebar || !opener || !scrim) {
        return;
    }
    const mobile = window.matchMedia("(max-width: 767.98px)");

    function open() {
        sidebar.classList.add("is-open");
        scrim.hidden = false;
        opener.setAttribute("aria-expanded", "true");
        document.body.classList.add("sidebar-locked");
        const first = sidebar.querySelector(".sidebar-link.is-active") || sidebar.querySelector(".sidebar-link");
        if (first) {
            first.focus();
        }
    }

    function close(returnFocus) {
        if (!sidebar.classList.contains("is-open")) {
            return;
        }
        sidebar.classList.remove("is-open");
        scrim.hidden = true;
        opener.setAttribute("aria-expanded", "false");
        document.body.classList.remove("sidebar-locked");
        if (returnFocus) {
            opener.focus();
        }
    }

    opener.addEventListener("click", open);
    document.querySelectorAll("[data-sidebar-close]").forEach((element) =>
        element.addEventListener("click", () => close(true)));
    document.addEventListener("keydown", (event) => {
        if (event.key === "Escape") {
            close(true);
        }
        if (event.key === "Tab" && sidebar.classList.contains("is-open") && mobile.matches) {
            const focusable = [...sidebar.querySelectorAll("a[href], button:not([disabled])")]
                .filter((element) => element.offsetParent !== null);
            const first = focusable[0];
            const last = focusable[focusable.length - 1];
            if (event.shiftKey && document.activeElement === first) {
                event.preventDefault();
                last.focus();
            } else if (!event.shiftKey && document.activeElement === last) {
                event.preventDefault();
                first.focus();
            }
        }
    });
    mobile.addEventListener("change", () => close(false));
});
