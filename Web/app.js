const API_BASE = "https://your-actual-tunnel-url.trycloudflare.com";

const alertBox = document.getElementById("alert-box");
const statusBadge = document.getElementById("status-badge");

function formatINR(value) {
  return "₹" + Number(value).toLocaleString("en-IN", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2
  });
}

function showAlert(message, isError = false) {
  alertBox.textContent = message;
  alertBox.className = "alert " + (isError ? "alert-error" : "alert-success");
}

function clearAlert() {
  alertBox.className = "alert hidden";
}

function switchTab(tabName) {
  document.querySelectorAll(".tab-btn").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.tab === tabName);
  });
  document.querySelectorAll(".tab-panel").forEach((panel) => {
    panel.classList.toggle("active", panel.id === "tab-" + tabName);
  });
}

function createCell(text) {
  const td = document.createElement("td");
  td.textContent = text;
  return td;
}

function emptyRow(tbody, colspan, message) {
  tbody.innerHTML = "";
  const tr = document.createElement("tr");
  const td = document.createElement("td");
  td.colSpan = colspan;
  td.className = "empty";
  td.textContent = message;
  tr.appendChild(td);
  tbody.appendChild(tr);
}

async function apiGet(url) {
  const res = await fetch(API_BASE + url);
  const data = await res.json();
  if (!res.ok || !data.ok) {
    throw new Error(data.message || "Request failed.");
  }
  return data;
}

async function apiPost(url, fields) {
  const res = await fetch(API_BASE + url, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded;charset=UTF-8" },
    body: new URLSearchParams(fields).toString()
  });
  const data = await res.json();
  if (!res.ok || !data.ok) {
    throw new Error(data.message || "Request failed.");
  }
  return data;
}

async function loadOverview() {
  try {
    const [custData, accData] = await Promise.all([
      apiGet("/api/customers"),
      apiGet("/api/accounts")
    ]);

    const customers = custData.customers;
    const accounts = accData.accounts;

    document.getElementById("stat-customers").textContent = customers.length;
    document.getElementById("stat-accounts").textContent = accounts.length;
    const total = accounts.reduce((sum, a) => sum + Number(a.balance), 0);
    document.getElementById("stat-balance").textContent = formatINR(total);

    statusBadge.textContent = "MySQL Connected";
    statusBadge.className = "badge badge-ok";

    const custBody = document.getElementById("customers-tbody");
    if (customers.length === 0) {
      emptyRow(custBody, 4, "No customers yet.");
    } else {
      custBody.innerHTML = "";
      customers.forEach((c) => {
        const tr = document.createElement("tr");
        tr.appendChild(createCell(c.customerId));
        tr.appendChild(createCell(c.name));
        tr.appendChild(createCell(c.email));
        tr.appendChild(createCell(c.phone));
        custBody.appendChild(tr);
      });
    }

    const select = document.getElementById("acc-customer");
    const previous = select.value;
    select.innerHTML = "";
    const placeholder = document.createElement("option");
    placeholder.value = "";
    placeholder.textContent = customers.length ? "-- Choose a customer --" : "-- Register a customer first --";
    select.appendChild(placeholder);

    customers.forEach((c) => {
      const opt = document.createElement("option");
      opt.value = c.customerId;
      opt.textContent = `${c.customerId} — ${c.name} (${c.email})`;
      select.appendChild(opt);
    });
    if (previous) select.value = previous;

    const accBody = document.getElementById("accounts-tbody");
    if (accounts.length === 0) {
      emptyRow(accBody, 4, "No accounts yet. Open one in the Customer & Account tab.");
    } else {
      accBody.innerHTML = "";
      accounts.forEach((a) => {
        const tr = document.createElement("tr");
        tr.appendChild(createCell(a.accountNumber));
        tr.appendChild(createCell(`${a.customerName} (ID: ${a.customerId})`));
        tr.appendChild(createCell(formatINR(a.balance)));

        const actionTd = document.createElement("td");
        const btn = document.createElement("button");
        btn.type = "button";
        btn.className = "btn btn-ghost btn-sm";
        btn.textContent = "Passbook";
        btn.addEventListener("click", () => {
          document.getElementById("pb-acc").value = a.accountNumber;
          switchTab("passbook");
          loadPassbook(a.accountNumber);
        });
        actionTd.appendChild(btn);
        tr.appendChild(actionTd);
        accBody.appendChild(tr);
      });
    }
  } catch (err) {
    statusBadge.textContent = "Connection Error";
    statusBadge.className = "badge badge-err";
    showAlert("Could not load data from server: " + err.message, true);
  }
}

async function loadPassbook(accNo) {
  const summary = document.getElementById("passbook-summary");
  const tbody = document.getElementById("passbook-tbody");

  try {
    const data = await apiGet("/api/passbook?accNo=" + encodeURIComponent(accNo));
    const acc = data.account;

    summary.textContent = `Account ${acc.accountNumber} — ${acc.customerName} | Current Balance: ${formatINR(acc.balance)}`;
    summary.classList.remove("hidden");

    if (data.transactions.length === 0) {
      emptyRow(tbody, 4, "No transactions yet for this account.");
      return;
    }

    tbody.innerHTML = "";
    data.transactions.forEach((t) => {
      const tr = document.createElement("tr");
      tr.appendChild(createCell(t.transactionId));

      const typeTd = document.createElement("td");
      const pill = document.createElement("span");
      const isCredit = t.type === "DEPOSIT" || t.type === "TRANSFER_IN";
      pill.className = "pill " + (isCredit ? "pill-in" : "pill-out");
      pill.textContent = t.type;
      typeTd.appendChild(pill);
      tr.appendChild(typeTd);

      tr.appendChild(createCell((isCredit ? "+ " : "- ") + formatINR(t.amount)));
      tr.appendChild(createCell(t.createdAt));
      tbody.appendChild(tr);
    });
  } catch (err) {
    summary.classList.add("hidden");
    emptyRow(tbody, 4, err.message);
    showAlert(err.message, true);
  }
}

document.querySelectorAll(".tab-btn").forEach((btn) => {
  btn.addEventListener("click", () => {
    clearAlert();
    switchTab(btn.dataset.tab);
  });
});

document.getElementById("refresh-btn").addEventListener("click", loadOverview);

document.getElementById("find-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const accNo = document.getElementById("find-acc").value.trim();
  const box = document.getElementById("find-result");
  try {
    const data = await apiGet("/api/find?accNo=" + encodeURIComponent(accNo));
    const a = data.account;
    box.textContent = `Account ${a.accountNumber} | Holder: ${a.customerName} (Customer ID: ${a.customerId}) | Balance: ${formatINR(a.balance)}`;
    box.classList.remove("hidden");
    clearAlert();
  } catch (err) {
    box.classList.add("hidden");
    showAlert(err.message, true);
  }
});

document.getElementById("customer-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const data = await apiPost("/api/customer", {
      name: document.getElementById("cust-name").value,
      email: document.getElementById("cust-email").value,
      phone: document.getElementById("cust-phone").value
    });
    e.target.reset();
    showAlert(data.message);
    await loadOverview();
  } catch (err) {
    showAlert(err.message, true);
  }
});

document.getElementById("account-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const data = await apiPost("/api/account", {
      customerId: document.getElementById("acc-customer").value,
      pin: document.getElementById("acc-pin").value,
      balance: document.getElementById("acc-balance").value
    });
    e.target.reset();
    showAlert(data.message);
    await loadOverview();
  } catch (err) {
    showAlert(err.message, true);
  }
});

document.getElementById("deposit-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const data = await apiPost("/api/deposit", {
      accNo: document.getElementById("dep-acc").value,
      amount: document.getElementById("dep-amount").value
    });
    e.target.reset();
    showAlert(data.message);
    await loadOverview();
  } catch (err) {
    showAlert(err.message, true);
  }
});

document.getElementById("withdraw-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const data = await apiPost("/api/withdraw", {
      accNo: document.getElementById("wd-acc").value,
      pin: document.getElementById("wd-pin").value,
      amount: document.getElementById("wd-amount").value
    });
    e.target.reset();
    showAlert(data.message);
    await loadOverview();
  } catch (err) {
    showAlert(err.message, true);
  }
});

document.getElementById("transfer-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const data = await apiPost("/api/transfer", {
      fromAccNo: document.getElementById("tr-from").value,
      toAccNo: document.getElementById("tr-to").value,
      pin: document.getElementById("tr-pin").value,
      amount: document.getElementById("tr-amount").value
    });
    e.target.reset();
    showAlert(data.message);
    await loadOverview();
  } catch (err) {
    showAlert(err.message, true);
  }
});

document.getElementById("passbook-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  clearAlert();
  await loadPassbook(document.getElementById("pb-acc").value.trim());
});

loadOverview();