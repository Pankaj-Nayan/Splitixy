// Recurring expense form: show the chosen group's members and the custom-share fields.
// No amounts are calculated here; the server validates shares against the total.
(function () {
    const form = document.getElementById("recurringForm");
    if (!form) {
        return;
    }
    const groupSelect = document.getElementById("groupId");

    function activeBox() {
        return form.querySelector('[data-members-for="' + (groupSelect ? groupSelect.value : "") + '"]');
    }

    function sync() {
        const groupId = groupSelect ? groupSelect.value : "";
        form.querySelectorAll("[data-members-for]").forEach(function (box) {
            const active = box.dataset.membersFor === groupId;
            box.hidden = !active;
            box.querySelectorAll("input, select").forEach(function (input) {
                input.disabled = !active;
            });
        });
        const empty = form.querySelector("[data-members-empty]");
        if (empty) {
            empty.hidden = groupId !== "";
        }
        const box = activeBox();
        if (!box) {
            return;
        }
        if (!box.querySelector("[data-split-type]:checked")) {
            box.querySelector('[data-split-type][value="EQUAL"]').checked = true;
        }
        const custom = box.querySelector('[data-split-type][value="CUSTOM"]').checked;
        box.querySelectorAll("[data-custom-only]").forEach(function (node) {
            node.hidden = !custom;
        });
    }

    if (groupSelect && groupSelect.tagName === "SELECT") {
        groupSelect.addEventListener("change", sync);
    }
    form.addEventListener("change", function (event) {
        if (event.target.matches("[data-split-type]")) {
            sync();
        }
    });
    sync();
}());
