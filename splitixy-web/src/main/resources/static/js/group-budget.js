(function () {
    const data = window.groupBudgetChartData;
    if (!data || typeof Chart === "undefined") {
        return;
    }

    Chart.defaults.font.family = getComputedStyle(document.body).fontFamily;
    Chart.defaults.font.size = 12;
    Chart.defaults.color = "#a99fb8";
    Chart.defaults.borderColor = "rgba(70, 59, 85, 0.5)";
    const palette = ["#bba3ec", "#7c55cf", "#82bd98", "#d9a85c", "#6fa8c9", "#df8080", "#9a8fb0"];

    const categoryCanvas = document.getElementById("categoryChart");
    if (categoryCanvas && data.categoryLabels.length > 0) {
        new Chart(categoryCanvas, {
            type: "doughnut",
            data: {
                labels: data.categoryLabels,
                datasets: [{
                    data: data.categoryValues,
                    backgroundColor: data.categoryLabels.map((_, index) => palette[index % palette.length]),
                    borderColor: "#1d1725",
                    borderWidth: 3
                }]
            },
            options: {
                responsive: true,
                maintainAspectRatio: false,
                plugins: {
                    legend: { position: "bottom", labels: { padding: 18, usePointStyle: true } }
                }
            }
        });
    }

    const budgetCanvas = document.getElementById("budgetChart");
    if (budgetCanvas) {
        new Chart(budgetCanvas, {
            type: "bar",
            data: {
                labels: ["Budget", "Actual spending"],
                datasets: [{
                    data: [data.budgetAmount, data.spentAmount],
                    backgroundColor: ["rgba(157, 128, 219, 0.25)", "rgba(187, 163, 236, 0.75)"],
                    borderColor: ["#9d80db", "#bba3ec"],
                    borderWidth: 1,
                    borderRadius: 0
                }]
            },
            options: {
                responsive: true,
                maintainAspectRatio: false,
                plugins: { legend: { display: false } },
                scales: { y: { beginAtZero: true } }
            }
        });
    }

    const trendCanvas = document.getElementById("trendChart");
    if (trendCanvas) {
        new Chart(trendCanvas, {
            type: "line",
            data: {
                labels: data.trendLabels,
                datasets: [{
                    label: "Group spending",
                    data: data.trendValues,
                    borderColor: "#9d80db",
                    backgroundColor: "rgba(157, 128, 219, 0.12)",
                    pointBackgroundColor: "#bba3ec",
                    pointRadius: data.trendLabels.length > 30 ? 0 : 3,
                    tension: 0.25,
                    fill: true
                }]
            },
            options: {
                responsive: true,
                maintainAspectRatio: false,
                plugins: { legend: { display: false } },
                scales: { y: { beginAtZero: true } }
            }
        });
    }
}());
