// Trip form: participant picker per group, category rows, and live estimates.
// All figures shown here come from GET /trips/estimate; nothing is calculated in the browser.
(function () {
    const form = document.getElementById("tripForm");
    if (!form) {
        return;
    }
    const groupSelect = document.getElementById("groupId");
    const startInput = document.getElementById("startDate");
    const endInput = document.getElementById("endDate");
    const output = document.getElementById("tripEstimate");
    const estimateUrl = form.dataset.estimateUrl;
    const money = new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR" });
    let timer = null;
    let requestId = 0;

    function currentGroup() {
        return groupSelect ? groupSelect.value : "";
    }

    function showParticipants() {
        const groupId = currentGroup();
        form.querySelectorAll("[data-participants-for]").forEach(function (box) {
            const active = box.dataset.participantsFor === groupId;
            box.hidden = !active;
            box.querySelectorAll("input").forEach(function (input) {
                input.disabled = !active;
            });
        });
        const empty = form.querySelector("[data-participants-empty]");
        if (empty) {
            empty.hidden = groupId !== "";
        }
    }

    function participantCount() {
        return form.querySelectorAll("input[name=participantIds]:checked:not(:disabled)").length;
    }

    // ---- category rows
    const rows = form.querySelector("[data-category-rows]");
    let rowSeq = rows ? rows.children.length : 0;

    function addRow() {
        const template = rows.querySelector("[data-category-row]");
        const row = template.cloneNode(true);
        rowSeq += 1;
        row.querySelectorAll("input").forEach(function (input) {
            const id = input.name + rowSeq;
            const label = row.querySelector('label[for="' + input.id + '"]');
            input.id = id;
            input.value = "";
            if (label) {
                label.htmlFor = id;
            }
        });
        rows.appendChild(row);
        row.querySelector("input").focus();
    }

    if (rows) {
        form.querySelector("[data-category-add]").addEventListener("click", addRow);
        rows.addEventListener("click", function (event) {
            const button = event.target.closest("[data-category-remove]");
            if (!button) {
                return;
            }
            const row = button.closest("[data-category-row]");
            if (rows.children.length > 1) {
                row.remove();
                rows.querySelector("input").focus();
            } else {
                row.querySelectorAll("input").forEach(function (input) { input.value = ""; });
            }
        });
    }

    // ---- estimates
    function element(tag, className, text) {
        const node = document.createElement(tag);
        if (className) {
            node.className = className;
        }
        if (text !== undefined && text !== null) {
            node.textContent = text;
        }
        return node;
    }

    function formatDate(value) {
        if (!value) {
            return "";
        }
        const date = new Date(value + "T00:00:00");
        return date.toLocaleDateString("en-IN", { day: "2-digit", month: "short", year: "numeric" });
    }

    function figure(label, value, note) {
        const box = element("div", "stat");
        box.appendChild(element("span", "stat-label", label));
        box.appendChild(element("strong", "stat-value", value));
        if (note) {
            box.appendChild(element("span", "stat-note", note));
        }
        return box;
    }

    function render(data) {
        output.replaceChildren();
        if (!data.sufficientHistory) {
            const empty = element("div", "trip-estimate-empty");
            empty.appendChild(element("strong", null, "Not enough history"));
            empty.appendChild(element("p", null, data.insufficientReason));
            output.appendChild(empty);
            appendPastTrips(data);
            return;
        }
        const stats = element("div", "trip-estimate-stats");
        if (data.estimatedTotal !== null) {
            stats.appendChild(figure("Suggested budget", money.format(data.estimatedTotal),
                data.tripDays + (data.tripDays === 1 ? " day, " : " days, ") + data.participants + " of " + data.groupMembers + " members"));
        }
        stats.appendChild(figure("Group spend per day", money.format(data.averagePerDay),
            "across " + data.historyDays + " days of history"));
        if (data.averagePerParticipantPerDay !== null) {
            stats.appendChild(figure("Per person per day", money.format(data.averagePerParticipantPerDay)));
        }
        output.appendChild(stats);

        if (data.formula) {
            const formula = element("p", "trip-formula");
            formula.appendChild(element("span", "stat-label", "How it’s calculated"));
            formula.appendChild(element("code", null, data.formula));
            output.appendChild(formula);
        } else {
            output.appendChild(element("p", "trip-muted", "Add the trip’s dates to turn this into a budget suggestion."));
        }

        output.appendChild(element("p", "trip-muted",
            "Based on " + data.expenseCount + " expenses (" + money.format(data.historyTotal) + ") from "
            + formatDate(data.historyStart) + " to " + formatDate(data.historyEnd) + "."));

        if (data.categories.length) {
            const table = element("table", "data-table trip-estimate-table");
            const caption = element("caption", null, "By category");
            table.appendChild(caption);
            const head = element("thead");
            const headRow = element("tr");
            headRow.appendChild(element("th", null, "Category"));
            headRow.appendChild(element("th", "num", "Per day"));
            if (data.tripDays !== null) {
                headRow.appendChild(element("th", "num", "For this trip"));
            }
            headRow.querySelectorAll("th").forEach(function (th) { th.scope = "col"; });
            head.appendChild(headRow);
            table.appendChild(head);
            const body = element("tbody");
            data.categories.forEach(function (category) {
                const row = element("tr");
                row.appendChild(element("td", null, category.category));
                row.appendChild(element("td", "num", money.format(category.perDay)));
                if (data.tripDays !== null) {
                    row.appendChild(element("td", "num", money.format(category.estimate)));
                }
                body.appendChild(row);
            });
            table.appendChild(body);
            output.appendChild(table);
        }

        if (data.travelSpending && data.travelSpending.expenseCount > 0) {
            output.appendChild(element("p", "trip-muted",
                "Travel, transport and accommodation so far: " + money.format(data.travelSpending.total)
                + " over " + data.travelSpending.expenseCount + " expenses."));
        }
        appendPastTrips(data);
    }

    function appendPastTrips(data) {
        if (!data.pastTrips || !data.pastTrips.length) {
            return;
        }
        output.appendChild(element("h3", "trip-estimate-subtitle", "Past trips in this group"));
        const list = element("ul", "trip-past-list");
        data.pastTrips.forEach(function (trip) {
            const item = element("li");
            item.appendChild(element("span", null, trip.name + " · " + trip.destination));
            item.appendChild(element("span", "trip-muted",
                money.format(trip.spent) + " over " + trip.days + (trip.days === 1 ? " day" : " days")
                + " (" + money.format(trip.perDay) + "/day)"));
            list.appendChild(item);
        });
        output.appendChild(list);
    }

    function showMessage(text, className) {
        output.replaceChildren(element("p", className || "trip-muted", text));
    }

    function loadEstimate() {
        const groupId = currentGroup();
        if (!groupId) {
            showMessage("Choose a group and dates to see what a trip like this has cost your group.");
            return;
        }
        const params = new URLSearchParams({ groupId: groupId, participants: String(participantCount()) });
        if (startInput.value) {
            params.set("startDate", startInput.value);
        }
        if (endInput.value) {
            params.set("endDate", endInput.value);
        }
        const id = ++requestId;
        output.setAttribute("aria-busy", "true");
        output.replaceChildren(element("div", "skeleton trip-estimate-skeleton"));
        fetch(estimateUrl + "?" + params.toString(), { headers: { Accept: "application/json" }, credentials: "same-origin" })
            .then(function (response) {
                return response.json().catch(function () { return {}; }).then(function (body) {
                    if (!response.ok) {
                        throw new Error(body.message || "Estimates are unavailable right now.");
                    }
                    return body;
                });
            })
            .then(function (data) {
                if (id === requestId) {
                    render(data);
                }
            })
            .catch(function (error) {
                if (id === requestId) {
                    showMessage(error.message || "Estimates are unavailable right now.", "alert alert-danger");
                }
            })
            .finally(function () {
                if (id === requestId) {
                    output.removeAttribute("aria-busy");
                }
            });
    }

    function scheduleEstimate() {
        window.clearTimeout(timer);
        timer = window.setTimeout(loadEstimate, 250);
    }

    if (groupSelect && groupSelect.tagName === "SELECT") {
        groupSelect.addEventListener("change", function () {
            showParticipants();
            scheduleEstimate();
        });
    }
    startInput.addEventListener("change", scheduleEstimate);
    endInput.addEventListener("change", scheduleEstimate);
    form.addEventListener("change", function (event) {
        if (event.target.name === "participantIds") {
            scheduleEstimate();
        }
    });

    showParticipants();
    if (currentGroup()) {
        loadEstimate();
    }
}());
