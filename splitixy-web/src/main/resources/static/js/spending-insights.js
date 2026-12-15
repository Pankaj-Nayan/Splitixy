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

    Chart.defaults.font.family = getComputedStyle(document.body).fontFamily;
    Chart.defaults.font.size = 12;
    Chart.defaults.color = "#a99fb8";
    const chartColors = [
        "#bba3ec", "#7c55cf", "#82bd98", "#d9a85c", "#6fa8c9",
        "#df8080", "#e1d6f5", "#9a8fb0", "#5e8f73", "#a77a3d"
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
                    borderColor: "#1d1725",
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
                    borderColor: "#9d80db",
                    backgroundColor: "rgba(157, 128, 219, .12)",
                    pointBackgroundColor: "#bba3ec",
                    pointBorderColor: "#1d1725",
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
                        grid: { color: "rgba(70, 59, 85, .5)" },
                        ticks: { color: "#a99fb8" }
                    },
                    y: {
                        beginAtZero: true,
                        grid: { color: "rgba(70, 59, 85, .5)" },
                        ticks: {
                            color: "#a99fb8",
                            callback: (value) => `₹${Number(value).toLocaleString("en-IN")}`
                        }
                    }
                }
            }
        });
    }
});
