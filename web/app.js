(function () {
  const badge = document.getElementById("wasmStatus");
  const term = document.getElementById("terminalOut");
  const headRefBadge = document.getElementById("headRefBadge");
  const shaBadge = document.getElementById("shaBadge");
  const pathEl = document.getElementById("filePath");
  const refEl = document.getElementById("branchRef");
  const bodyEl = document.getElementById("fileBody");
  const msgEl = document.getElementById("commitMsg");

  document.querySelectorAll("[data-action]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const act = btn.dataset.action;
      dispatch(act, act === "cat_head" ? "" : refEl.value);
    });
  });

  document.getElementById("commitPrimaryBtn").addEventListener("click", () => {
    dispatch("commit_all", "");
  });

  function dispatch(action, targetRef) {
    if (typeof window.jmjDemoDispatch !== "function") return;
    const res = JSON.parse(window.jmjDemoDispatch(JSON.stringify({
      action: action,
      file_path: pathEl.value,
      content: bodyEl.value,
      message: msgEl.value,
      target_ref: targetRef || ""
    })));

    if (!res.ok) {
      term.textContent = "GitException:\n  " + res.error;
      return;
    }

    headRefBadge.textContent = res.head;
    shaBadge.textContent = res.head_sha || "unborn";
    term.textContent = res.output;
    document.getElementById("mSha").textContent = res.head_sha || "—";
    document.getElementById("mObjs").textContent = res.object_count;
    document.getElementById("mBranches").textContent = res.branch_count;
  }

  try {
    if (typeof main === "function") {
      main([]);
    }
    badge.textContent = "TeaVM Java AOT Active";
    badge.classList.add("ready");
    dispatch("write_diff", "");
  } catch (err) {
    badge.textContent = "TeaVM Boot Error";
    term.textContent = "Failed to initialize teavm.js: " + err.message;
  }
})();
