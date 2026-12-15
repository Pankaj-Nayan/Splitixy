/* Bar chart of server-provided points: the dashboard's monthly share and a trip's daily spend. */
document.addEventListener("DOMContentLoaded", () => {
    const canvas = document.getElementById("dashboardTrendChart")
        || document.querySelector("canvas[data-trend-chart]");
    if (!canvas || !window.Chart || !window.SplitixyChart) {
        return;
    }
    const theme = window.SplitixyChart;
    theme.apply();
    const points = [...document.querySelectorAll(".trend-data span")].map((node) => ({
        label: node.dataset.label,
        value: Number(node.dataset.value)
    }));
    new Chart(canvas, {
        type: "bar",
        data: {
            labels: points.map((point) => point.label),
            datasets: [{
                label: canvas.dataset.seriesLabel || "Your share",
                data: points.map((point) => point.value),
                backgroundColor: points.map((_, index) =>
                    index === points.length - 1 ? theme.color("accent") : theme.color("accent-soft")),
                borderRadius: 2,
                maxBarThickness: 36
            }]
        },
        options: {
            responsive: true,
            maintainAspectRatio: false,
            plugins: {
                legend: { display: false },
                tooltip: { callbacks: { label: (context) => theme.money(context.raw) } }
            },
            scales: {
                x: { grid: { display: false } },
                y: {
                    beginAtZero: true,
                    border: { display: false },
                    ticks: { callback: (value) => "₹" + Number(value).toLocaleString("en-IN") }
                }
            }
        }
    });
});
