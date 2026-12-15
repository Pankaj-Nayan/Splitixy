(function () {
    const data = window.groupBudgetChartData;
    if (!data || typeof Chart === "undefined" || !window.SplitixyChart) {
        return;
    }

    const theme = window.SplitixyChart;
    theme.apply();
    const palette = theme.palette();

    const categoryCanvas = document.getElementById("categoryChart");
    if (categoryCanvas && data.categoryLabels.length > 0) {
        new Chart(categoryCanvas, {
            type: "doughnut",
            data: {
                labels: data.categoryLabels,
                datasets: [{
                    data: data.categoryValues,
                    backgroundColor: data.categoryLabels.map((_, index) => palette[index % palette.length]),
                    borderColor: theme.color("bg-raised"),
                    borderWidth: 2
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
                    backgroundColor: [theme.color("accent-soft"), theme.color("accent")],
                    borderColor: [theme.color("accent-soft"), theme.color("accent")],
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
                    borderColor: theme.color("accent"),
                    backgroundColor: theme.alpha("accent", 0.08),
                    pointBackgroundColor: theme.color("accent"),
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
