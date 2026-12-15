/*
 * Shared Chart.js theme. Reads colours from the CSS custom properties in
 * tokens.css so charts always match the design system. Load after Chart.js
 * and before any page chart script:
 *
 *   SplitixyChart.apply();                 // set Chart.defaults
 *   SplitixyChart.palette()                // ["#6E4A6F", ...] (--chart-1..8)
 *   SplitixyChart.color("accent")          // value of --accent
 *   SplitixyChart.alpha("accent", 0.12)    // same colour with alpha
 *   SplitixyChart.money(1234.5)            // "₹1,234.50" (display only)
 *
 * No financial maths happens here: values come from the server.
 */
(function () {
    function color(name) {
        return getComputedStyle(document.documentElement)
            .getPropertyValue("--" + name).trim();
    }

    function alpha(name, opacity) {
        const hex = color(name).replace("#", "");
        if (!/^[0-9a-fA-F]{6}$/.test(hex)) {
            return color(name);
        }
        const r = parseInt(hex.slice(0, 2), 16);
        const g = parseInt(hex.slice(2, 4), 16);
        const b = parseInt(hex.slice(4, 6), 16);
        return "rgba(" + r + ", " + g + ", " + b + ", " + opacity + ")";
    }

    function palette() {
        const colours = [];
        for (let index = 1; index <= 8; index++) {
            const value = color("chart-" + index);
            if (value) {
                colours.push(value);
            }
        }
        return colours;
    }

    function money(value) {
        return "₹" + Number(value).toLocaleString("en-IN", {
            minimumFractionDigits: 2,
            maximumFractionDigits: 2
        });
    }

    function apply() {
        if (typeof Chart === "undefined") {
            return false;
        }
        Chart.defaults.font.family = color("font-sans") || getComputedStyle(document.body).fontFamily;
        Chart.defaults.font.size = 12;
        Chart.defaults.color = color("chart-text");
        Chart.defaults.borderColor = color("chart-grid");
        Chart.defaults.plugins.tooltip.backgroundColor = color("ink");
        Chart.defaults.plugins.tooltip.titleColor = color("bg-raised");
        Chart.defaults.plugins.tooltip.bodyColor = color("bg-raised");
        Chart.defaults.plugins.tooltip.padding = 10;
        Chart.defaults.plugins.tooltip.cornerRadius = 6;
        Chart.defaults.plugins.tooltip.displayColors = false;
        Chart.defaults.plugins.legend.labels.usePointStyle = true;
        Chart.defaults.plugins.legend.labels.boxWidth = 8;
        Chart.defaults.elements.line.borderWidth = 2;
        Chart.defaults.elements.point.radius = 3;
        Chart.defaults.elements.bar.borderRadius = 2;
        return true;
    }

    window.SplitixyChart = { color: color, alpha: alpha, palette: palette, money: money, apply: apply };
}());
