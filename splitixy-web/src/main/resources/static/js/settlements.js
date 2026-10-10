document.querySelectorAll(".payment-form").forEach((form) => {
    form.addEventListener("submit", (event) => {
        event.preventDefault();
        openPaymentConfirmation(form);
    });
});

async function openPaymentConfirmation(form) {
    const confirmationUrl = form.action + "/confirmation";

    try {
        const response = await fetch(confirmationUrl, {
            method: "GET",
            credentials: "same-origin",
            headers: { Accept: "application/json" }
        });
        const result = response.headers.get("content-type")?.includes("application/json")
            ? await response.json()
            : null;
        if (!response.ok) {
            throw new Error(result?.message || "This payment is no longer available.");
        }

        let dialog = document.querySelector(".payment-dialog");
        if (!dialog) {
            dialog = document.createElement("dialog");
            dialog.className = "payment-dialog";
            dialog.innerHTML = `
                <form method="dialog" class="payment-confirmation-card">
                    <h2>Confirm Payment</h2>
                    <p class="dialog-question">Are you sure you want to pay <strong data-dialog-creditor></strong> <strong class="dialog-amount"></strong>?</p>
                    <p class="dialog-disclaimer">Simulated payment — no real money is transferred.</p>
                    <div class="dialog-actions">
                        <button type="button" class="app-button-secondary dialog-cancel">Cancel</button>
                        <button type="button" class="pay-button dialog-confirm"><span>Yes, Pay</span></button>
                    </div>
                </form>`;
            document.body.append(dialog);
        }

        dialog.querySelector("[data-dialog-creditor]").textContent = result.creditor;
        dialog.querySelector(".dialog-amount").textContent = "₹" + Number(result.amount).toFixed(2);

        const close = () => dialog.close();
        dialog.querySelector(".dialog-cancel").onclick = close;
        dialog.querySelector(".dialog-confirm").onclick = () => submitPayment(form, dialog);

        if (typeof dialog.showModal === "function") dialog.showModal();
        else dialog.setAttribute("open", "");
    } catch (error) {
        showPaymentToast(error instanceof Error ? error.message : "This payment is no longer available.", "error");
    }
}

async function submitPayment(form, dialog) {
    const confirmButton = dialog.querySelector(".dialog-confirm");
    if (confirmButton.disabled) return;
    confirmButton.disabled = true;
    confirmButton.classList.add("is-loading");

    const referenceInput = form.querySelector("input[name='transactionReference']");
    if (!referenceInput.value) referenceInput.value = "SIM-" + cryptoRandomString();

    try {
        const response = await fetch(form.action, {
            method: "POST",
            body: new URLSearchParams(new FormData(form)),
            credentials: "same-origin",
            headers: { Accept: "application/json" }
        });
        const contentType = response.headers.get("content-type") || "";
        const result = contentType.includes("application/json") ? await response.json() : null;
        if (!response.ok) throw new Error(result?.message || "The simulated payment could not be completed.");

        dialog.close();
        showPaymentToast("Payment successful!", "success");
        window.setTimeout(() => window.location.reload(), 600);
    } catch (error) {
        showPaymentToast(error instanceof Error ? error.message : "The simulated payment could not be completed.", "error");
    } finally {
        confirmButton.disabled = false;
        confirmButton.classList.remove("is-loading");
    }
}

function cryptoRandomString() {
    if (window.crypto && window.crypto.getRandomValues) {
        const bytes = new Uint8Array(8);
        window.crypto.getRandomValues(bytes);
        return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("").toUpperCase();
    }
    return Math.random().toString(36).slice(2).toUpperCase();
}

function showPaymentToast(message, state) {
    let toast = document.querySelector(".payment-toast");
    if (!toast) {
        toast = document.createElement("div");
        toast.className = "payment-toast";
        document.body.append(toast);
    }
    toast.textContent = message;
    toast.className = "payment-toast is-visible " + (state === "error" ? "payment-toast-error" : "payment-toast-success");
    toast.setAttribute("role", state === "error" ? "alert" : "status");
    toast.setAttribute("aria-live", state === "error" ? "assertive" : "polite");
    window.clearTimeout(toast.hideTimer);
    toast.hideTimer = window.setTimeout(() => toast.classList.remove("is-visible"), 5000);
}
