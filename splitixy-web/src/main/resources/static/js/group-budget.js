(function () {
    const data = window.groupBudgetChartData;
    if (!data || typeof Chart === "undefined") {
        return;
    }

    Chart.defaults.color = "#a99bbe";
    Chart.defaults.borderColor = "rgba(155, 119, 184, 0.2)";
    const palette = ["#c3a5ed", "#9d75c8", "#76509e", "#d9c6f5", "#684080", "#a99bbe"];

    const categoryCanvas = document.getElementById("categoryChart");
    if (categoryCanvas && data.categoryLabels.length > 0) {
        new Chart(categoryCanvas, {
            type: "doughnut",
            data: {
                labels: data.categoryLabels,
                datasets: [{
                    data: data.categoryValues,
                    backgroundColor: data.categoryLabels.map((_, index) => palette[index % palette.length]),
                    borderColor: "#100d16",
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
                    backgroundColor: ["rgba(157, 117, 200, 0.55)", "rgba(195, 165, 237, 0.8)"],
                    borderColor: ["#9d75c8", "#c3a5ed"],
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
                    borderColor: "#c3a5ed",
                    backgroundColor: "rgba(157, 117, 200, 0.16)",
                    pointBackgroundColor: "#c3a5ed",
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
