document.addEventListener("DOMContentLoaded", () => {
    const period = document.getElementById("period");
    const customDates = document.querySelector(".custom-date-fields");
    if (period && customDates) {
        const syncCustomDates = () => {
            const visible = period.value === "custom";
            customDates.classList.toggle("is-visible", visible);
            customDates.querySelectorAll("input").forEach((input) => {
                input.disabled = !visible;
                input.required = visible;
            });
        };
        period.addEventListener("change", syncCustomDates);
        syncCustomDates();
    }

    if (!window.Chart) {
        return;
    }

    const chartColors = [
        "#c3a5ed", "#8e69c6", "#d4bdf1", "#73509d", "#aa8ad0",
        "#5f467d", "#e0d1f4", "#9574b9", "#49365f", "#b99cdd"
    ];
    const rows = [...document.querySelectorAll(".insights-table tbody tr")];
    const categories = rows.map((row) => ({
        label: row.dataset.label,
        value: Number(row.dataset.value)
    })).filter((item) => item.label && Number.isFinite(item.value));
    const categoryCanvas = document.getElementById("categoryChart");
    if (categoryCanvas && categories.length) {
        new Chart(categoryCanvas, {
            type: "doughnut",
            data: {
                labels: categories.map((item) => item.label),
                datasets: [{
                    data: categories.map((item) => item.value),
                    backgroundColor: categories.map((_, index) =>
                        chartColors[index % chartColors.length]),
                    borderColor: "#15111d",
                    borderWidth: 3,
                    hoverOffset: 8
                }]
            },
            options: {
                responsive: true,
                cutout: "66%",
                plugins: {
                    legend: { display: false },
                    tooltip: {
                        callbacks: {
                            label: (context) =>
                                `${context.label}: ₹${Number(context.raw).toLocaleString("en-IN", {
                                    minimumFractionDigits: 2,
                                    maximumFractionDigits: 2
                                })}`
                        }
                    }
                }
            }
        });
    }

    const trendCanvas = document.getElementById("trendChart");
    const trendNodes = [...document.querySelectorAll(".trend-data span")];
    if (trendCanvas && trendNodes.length) {
        new Chart(trendCanvas, {
            type: "line",
            data: {
                labels: trendNodes.map((node) => node.dataset.label),
                datasets: [{
                    label: "Your share",
                    data: trendNodes.map((node) => Number(node.dataset.value)),
                    borderColor: "#c3a5ed",
                    backgroundColor: "rgba(142, 105, 198, .18)",
                    pointBackgroundColor: "#e0d1f4",
                    pointBorderColor: "#15111d",
                    pointRadius: 4,
                    pointHoverRadius: 6,
                    borderWidth: 2,
                    fill: true,
                    tension: .32
                }]
            },
            options: {
                responsive: true,
                maintainAspectRatio: false,
                plugins: {
                    legend: { display: false },
                    tooltip: {
                        callbacks: {
                            label: (context) =>
                                `₹${Number(context.raw).toLocaleString("en-IN", {
                                    minimumFractionDigits: 2,
                                    maximumFractionDigits: 2
                                })}`
                        }
                    }
                },
                scales: {
                    x: {
                        grid: { color: "rgba(155, 119, 184, .12)" },
                        ticks: { color: "#a99bbe" }
                    },
                    y: {
                        beginAtZero: true,
                        grid: { color: "rgba(155, 119, 184, .16)" },
                        ticks: {
                            color: "#a99bbe",
                            callback: (value) => `₹${Number(value).toLocaleString("en-IN")}`
                        }
                    }
                }
            }
        });
    }
});
