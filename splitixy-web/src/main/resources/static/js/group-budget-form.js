(function () {
    const rows = document.getElementById("categoryRows");
    const addButton = document.getElementById("addCategoryRow");
    if (!rows || !addButton) {
        return;
    }

    addButton.addEventListener("click", function () {
        const row = document.createElement("div");
        row.className = "category-allocation-row";
        row.innerHTML = [
            '<div class="form-field"><label>Category</label>',
            '<input name="categoryName" maxlength="64" placeholder="e.g. Food"></div>',
            '<div class="form-field"><label>Allocated amount (₹)</label>',
            '<input name="categoryAmount" type="number" min="0" step="0.01" placeholder="5000.00"></div>',
            '<button class="allocation-remove" type="button" aria-label="Remove category">×</button>'
        ].join("");
        rows.appendChild(row);
    });

    rows.addEventListener("click", function (event) {
        const button = event.target.closest(".allocation-remove");
        if (!button) {
            return;
        }
        const row = button.closest(".category-allocation-row");
        if (row && rows.children.length > 1) {
            row.remove();
        } else if (row) {
            row.querySelectorAll("input").forEach(function (input) {
                input.value = "";
            });
        }
    });
}());
