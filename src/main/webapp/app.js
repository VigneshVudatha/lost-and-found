// Lost & Found Web Application — Java 21 + Jakarta Servlets + JDBC + MySQL
// Zero Firebase dependencies remain in this file (Auth: Phase 4, Items: Phase 5, Claims: Phase 6).

// ============ APP STATE ============
let currentUser = null;
let csrfToken = null;
let authMode = 'login'; // 'login' | 'register'
// ============ MAP GLOBAL STATE ============
let lostMap, foundMap;
let lostMarker = null;
let foundMarker = null;
let lostLat = null, lostLng = null;
let foundLat = null, foundLng = null;
let userLat = null;
let userLng = null;
let userMarkerLost = null;
let userMarkerFound = null;
let itemMaps = [];
let searchTimer = null;
let loadSeq = 0;

// Toast notifications
function showToast(text, type = 'info', ms = 2500) {
  const t = document.getElementById('toast');
  if (!t) return;
  t.className = 'toast ' + (type === 'success' ? 'success' : type === 'error' ? 'error' : '');
  t.textContent = text;
  t.classList.remove('hidden');
  t.style.opacity = '1';
  setTimeout(() => { t.classList.add('hidden'); }, ms);
}

// ============ JAVA SESSION AUTHENTICATION ============

function setAuthMessage(text, type = '') {
  const msgEl = document.getElementById("authMessage");
  if (!msgEl) return;
  if (!text) {
    msgEl.textContent = "";
    msgEl.className = "msg";
    return;
  }
  msgEl.textContent = text;
  msgEl.className = type ? `msg show ${type}` : "msg show";
}

function setAuthMode(mode) {
  authMode = mode;
  const titleEl = document.getElementById("auth-title");
  const subtitleEl = document.getElementById("authSubtitle");
  const nameGroup = document.getElementById("nameGroup");
  const confirmGroup = document.getElementById("confirmPasswordGroup");
  const passwordEl = document.getElementById("password");
  const primaryBtn = document.getElementById("loginSubmitBtn");
  const secondaryBtn = document.getElementById("signupSubmitBtn");

  if (mode === 'register') {
    if (titleEl) titleEl.textContent = "Create Account";
    if (subtitleEl) subtitleEl.textContent = "Register to report items and claim rewards";
    if (nameGroup) nameGroup.classList.remove('hidden');
    if (confirmGroup) confirmGroup.classList.remove('hidden');
    if (passwordEl) passwordEl.setAttribute("autocomplete", "new-password");
    if (primaryBtn) {
      primaryBtn.textContent = "Create Account";
      primaryBtn.setAttribute("onclick", "signup()");
    }
    if (secondaryBtn) {
      secondaryBtn.textContent = "Back to Login";
      secondaryBtn.setAttribute("onclick", "login()");
    }
  } else {
    if (titleEl) titleEl.textContent = "Welcome Back";
    if (subtitleEl) subtitleEl.textContent = "Login or create an account to continue";
    if (nameGroup) nameGroup.classList.add('hidden');
    if (confirmGroup) confirmGroup.classList.add('hidden');
    if (passwordEl) passwordEl.setAttribute("autocomplete", "current-password");
    if (primaryBtn) {
      primaryBtn.textContent = "Login";
      primaryBtn.setAttribute("onclick", "login()");
    }
    if (secondaryBtn) {
      secondaryBtn.textContent = "Create Account";
      secondaryBtn.setAttribute("onclick", "signup()");
    }
  }
  setAuthMessage("");
}

function clearAuthInputs() {
  ["name", "email", "password", "confirmPassword"].forEach(fieldId => {
    const el = document.getElementById(fieldId);
    if (el) el.value = "";
  });
}

function setAuthButtonsDisabled(disabled) {
  const loginBtn = document.getElementById("loginSubmitBtn");
  const signupBtn = document.getElementById("signupSubmitBtn");
  if (loginBtn) loginBtn.disabled = disabled;
  if (signupBtn) signupBtn.disabled = disabled;
}

async function ensureCsrfToken() {
  if (csrfToken) return csrfToken;
  await fetchCurrentUser();
  return csrfToken;
}

// Fetch current authenticated user & CSRF token from Java backend
async function fetchCurrentUser() {
  try {
    const res = await fetch("api/auth/me", {
      method: "GET",
      credentials: "same-origin",
      headers: { "Accept": "application/json" }
    });
    const data = await res.json();
    if (data && typeof data.csrfToken === "string") {
      csrfToken = data.csrfToken;
    }
    if (res.ok && data && data.authenticated && data.user) {
      currentUser = data.user;
    } else {
      currentUser = null;
    }
  } catch (err) {
    currentUser = null;
  }
  updateAuthUI();
  return currentUser;
}

// SIGN UP
window.signup = async function () {
  if (authMode !== 'register') {
    setAuthMode('register');
    return;
  }

  const name = (document.getElementById("name")?.value || "").trim();
  const email = (document.getElementById("email")?.value || "").trim().toLowerCase();
  const password = document.getElementById("password")?.value || "";
  const confirmPassword = document.getElementById("confirmPassword")?.value || "";

  if (!name || name.length < 2 || name.length > 100) {
    setAuthMessage("Please enter your name (2–100 characters).", "error");
    return;
  }
  if (!email) {
    setAuthMessage("Please enter your email address.", "error");
    return;
  }
  if (password.length < 8) {
    setAuthMessage("Password must be at least 8 characters.", "error");
    return;
  }
  if (new TextEncoder().encode(password).length > 72) {
    setAuthMessage("Password must not exceed 72 bytes.", "error");
    return;
  }
  if (password !== confirmPassword) {
    setAuthMessage("Passwords do not match.", "error");
    return;
  }

  setAuthMessage("Creating account...");
  setAuthButtonsDisabled(true);

  try {
    const token = await ensureCsrfToken();
    const res = await fetch("api/auth/register", {
      method: "POST",
      credentials: "same-origin",
      headers: {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "X-CSRF-Token": token || ""
      },
      body: JSON.stringify({ name, email, password })
    });

    const data = await res.json();
    if (!res.ok) {
      const errMsg = data.error || "Registration failed. Please try again.";
      setAuthMessage(errMsg, "error");
      showToast(errMsg, "error");
      return;
    }

    if (typeof data.csrfToken === "string") csrfToken = data.csrfToken;
    currentUser = data.user || null;
    clearAuthInputs();
    updateAuthUI();
    setAuthMessage(`Account created! Welcome, ${currentUser?.name || email}!`, "success");
    showToast("Signup successful!", "success");
    setTimeout(() => {
      setAuthMode('login');
      showSection('home');
    }, 800);
  } catch (error) {
    setAuthMessage("Network error. Please ensure the server is running.", "error");
    showToast("Network error during signup.", "error");
  } finally {
    setAuthButtonsDisabled(false);
  }
};

// LOGIN
window.login = async function () {
  if (authMode !== 'login') {
    setAuthMode('login');
    return;
  }

  const email = (document.getElementById("email")?.value || "").trim().toLowerCase();
  const password = document.getElementById("password")?.value || "";

  if (!email || !password) {
    setAuthMessage("Please enter email and password.", "error");
    return;
  }

  setAuthMessage("Logging in...");
  setAuthButtonsDisabled(true);

  try {
    const token = await ensureCsrfToken();
    const res = await fetch("api/auth/login", {
      method: "POST",
      credentials: "same-origin",
      headers: {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "X-CSRF-Token": token || ""
      },
      body: JSON.stringify({ email, password })
    });

    const data = await res.json();
    if (!res.ok) {
      const errMsg = data.error || "Invalid email or password.";
      setAuthMessage(errMsg, "error");
      showToast(errMsg, "error");
      return;
    }

    if (typeof data.csrfToken === "string") csrfToken = data.csrfToken;
    currentUser = data.user || null;
    clearAuthInputs();
    updateAuthUI();
    setAuthMessage(`Welcome back, ${currentUser?.name || email}!`, "success");
    showToast("Login successful!", "success");
    setTimeout(() => showSection('home'), 800);
  } catch (error) {
    setAuthMessage("Network error. Please ensure the server is running.", "error");
    showToast("Network error during login.", "error");
  } finally {
    setAuthButtonsDisabled(false);
  }
};

// LOGOUT
async function logout() {
  try {
    const token = await ensureCsrfToken();
    const res = await fetch("api/auth/logout", {
      method: "POST",
      credentials: "same-origin",
      headers: {
        "Accept": "application/json",
        "X-CSRF-Token": token || ""
      }
    });

    if (!res.ok) {
      const data = await res.json().catch(() => ({}));
      showToast(data.error || "Logout failed.", "error");
      return;
    }

    currentUser = null;
    csrfToken = null;
    await fetchCurrentUser(); // obtain fresh CSRF token for subsequent logins
    setAuthMode('login');
    showToast("Logged out", "success");
    showSection('home');
  } catch (error) {
    showToast("Network error during logout.", "error");
  }
}

window.logout = logout;

function updateAuthUI() {
  const loginBtn = document.getElementById('loginBtn');
  const logoutBtn = document.getElementById('logoutBtn');
  const pointsEl = document.getElementById('pointsDisplay');

  if (currentUser) {
    if (loginBtn) loginBtn.classList.add('hidden');
    if (logoutBtn) logoutBtn.classList.remove('hidden');

    if (pointsEl) {
      const pts = Number.isFinite(currentUser.points) ? currentUser.points : 0;
      pointsEl.textContent = `⭐ Points: ${pts}`;
      pointsEl.classList.remove('hidden');
    }
  } else {
    if (loginBtn) loginBtn.classList.remove('hidden');
    if (logoutBtn) logoutBtn.classList.add('hidden');
    if (pointsEl) pointsEl.classList.add('hidden');
  }
}

// ============ ITEM MANAGEMENT ============
// ============ MAP INITIALIZATION ============
function getUserLocation(callback) {
  if (!navigator.geolocation) {
    showToast("Location not supported by browser.", "error");
    callback(20.5937, 78.9629);
    return;
  }

  navigator.geolocation.getCurrentPosition(
    (pos) => {
      userLat = pos.coords.latitude;
      userLng = pos.coords.longitude;
      callback(userLat, userLng);
    },
    () => {
      callback(20.5937, 78.9629); // fallback
    },
    { enableHighAccuracy: true }
  );
}
function initLostMap() {
  if (lostMap) return;

  getUserLocation((lat, lng) => {
    lostMap = L.map('lostMap').setView([lat, lng], 16);

    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      attribution: '© OpenStreetMap contributors'
    }).addTo(lostMap);

    // User live location (blue dot)
    userMarkerLost = L.circleMarker([lat, lng], {
      radius: 8,
      fillColor: "#1e90ff",
      color: "#fff",
      weight: 2,
      fillOpacity: 1
    }).addTo(lostMap).bindPopup("You are here").openPopup();

    lostMap.on('click', (e) => {
      lostLat = e.latlng.lat;
      lostLng = e.latlng.lng;

      if (lostMarker) {
        lostMarker.setLatLng(e.latlng);
      } else {
        lostMarker = L.marker(e.latlng).addTo(lostMap);
      }
    });

    setTimeout(() => { if (lostMap) lostMap.invalidateSize(); }, 100);
  });
}

function initFoundMap() {
  if (foundMap) return;

  getUserLocation((lat, lng) => {
    foundMap = L.map('foundMap').setView([lat, lng], 16);

    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      attribution: '© OpenStreetMap contributors'
    }).addTo(foundMap);

    userMarkerFound = L.circleMarker([lat, lng], {
      radius: 8,
      fillColor: "#1e90ff",
      color: "#fff",
      weight: 2,
      fillOpacity: 1
    }).addTo(foundMap).bindPopup("You are here").openPopup();

    foundMap.on('click', (e) => {
      foundLat = e.latlng.lat;
      foundLng = e.latlng.lng;

      if (foundMarker) {
        foundMarker.setLatLng(e.latlng);
      } else {
        foundMarker = L.marker(e.latlng).addTo(foundMap);
      }
    });

    setTimeout(() => { if (foundMap) foundMap.invalidateSize(); }, 100);
  });
}

function setFormMessage(elementId, text, type = '') {
  const el = document.getElementById(elementId);
  if (!el) return;
  if (!text) {
    el.textContent = "";
    el.className = "msg";
    return;
  }
  el.textContent = text;
  el.className = type ? `msg show ${type}` : "msg show";
}

function calculateDistance(lat1, lng1, lat2, lng2) {
  const R = 6371; // Earth radius in KM
  const dLat = (lat2 - lat1) * Math.PI / 180;
  const dLng = (lng2 - lng1) * Math.PI / 180;

  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(lat1 * Math.PI / 180) *
    Math.cos(lat2 * Math.PI / 180) *
    Math.sin(dLng / 2) * Math.sin(dLng / 2);

  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return (R * c).toFixed(1); // km
}

function timeAgo(timestamp) {
  if (!timestamp) return "";
  const date = typeof timestamp.toDate === "function"
    ? timestamp.toDate()
    : new Date(timestamp);

  if (Number.isNaN(date.getTime())) return "";

  const seconds = Math.max(0, Math.floor((Date.now() - date.getTime()) / 1000));

  const intervals = [
    { label: "year", seconds: 31536000 },
    { label: "month", seconds: 2592000 },
    { label: "day", seconds: 86400 },
    { label: "hour", seconds: 3600 },
    { label: "minute", seconds: 60 }
  ];

  for (const interval of intervals) {
    const count = Math.floor(seconds / interval.seconds);
    if (count >= 1) {
      return `${count} ${interval.label}${count > 1 ? "s" : ""} ago`;
    }
  }

  return "just now";
}

function clearItemMaps() {
  itemMaps.forEach(m => {
    try { m.remove(); } catch (e) { /* ignore cleanup errors */ }
  });
  itemMaps = [];
}

function appendEmptyMessage(container, text) {
  if (!container) return;
  const p = document.createElement("p");
  p.className = "muted";
  p.textContent = text;
  container.appendChild(p);
}

// Build item card safely with textContent + addEventListener (prevents XSS)
function buildItemCard(item) {
  const card = document.createElement("div");
  card.className = "item-card " + (item.itemType === "LOST" ? "lost" : "found");

  if (typeof item.imageUrl === "string" && item.imageUrl.startsWith("api/images/")) {
    const img = document.createElement("img");
    img.src = item.imageUrl;
    img.alt = item.title || "Item image";
    img.className = "item-image";
    card.appendChild(img);
  }

  const title = document.createElement("h4");
  title.textContent = item.title || "Untitled Item";
  card.appendChild(title);

  // Claim / View Claims controls backed by Java ClaimServlet
  if (currentUser && !item.isOwner) {
    const claimBtn = document.createElement("button");
    claimBtn.type = "button";
    claimBtn.className = "btn btn-claim";
    claimBtn.textContent = "Claim Item";
    claimBtn.addEventListener("click", () => {
      window.claimItem(item.id, claimBtn);
    });
    card.appendChild(claimBtn);
  } else if (currentUser && item.isOwner) {
    const viewClaimsBtn = document.createElement("button");
    viewClaimsBtn.type = "button";
    viewClaimsBtn.className = "btn btn-approve";
    viewClaimsBtn.textContent = "View Claims";

    const claimsPanel = document.createElement("div");
    claimsPanel.className = "claims-panel hidden";
    claimsPanel.style.marginTop = "8px";
    claimsPanel.style.padding = "10px";
    claimsPanel.style.borderRadius = "8px";
    claimsPanel.style.border = "1px solid #cbd5e1";

    viewClaimsBtn.addEventListener("click", async () => {
      const opening = claimsPanel.classList.contains("hidden");
      if (opening) {
        claimsPanel.classList.remove("hidden");
        viewClaimsBtn.textContent = "Hide Claims";
        await window.loadItemClaims(item.id, claimsPanel);
      } else {
        claimsPanel.classList.add("hidden");
        viewClaimsBtn.textContent = "View Claims";
      }
    });

    card.appendChild(viewClaimsBtn);
    card.appendChild(claimsPanel);
  }

  const meta = document.createElement("p");
  let metaText = `${item.category || ""} • ${item.location || ""}`;
  if (
    userLat !== null && userLng !== null &&
    typeof item.latitude === "number" && typeof item.longitude === "number"
  ) {
    metaText += ` • 📍 ${calculateDistance(userLat, userLng, item.latitude, item.longitude)} km away`;
  }
  meta.textContent = metaText;
  card.appendChild(meta);

  if (item.description) {
    const desc = document.createElement("p");
    desc.textContent = item.description;
    card.appendChild(desc);
  }

  const contact = document.createElement("p");
  contact.textContent = item.contactVisible && item.contact
    ? `📞 ${item.contact}`
    : "🔒 Login to view contact details";
  card.appendChild(contact);

  const created = timeAgo(item.createdAt);
  if (created) {
    const timeEl = document.createElement("small");
    timeEl.style.color = "#64748b";
    timeEl.style.fontSize = "13px";
    timeEl.textContent = `🕒 ${created}`;
    card.appendChild(timeEl);
  }

  let mapDiv = null;
  if (typeof item.latitude === "number" && typeof item.longitude === "number") {
    mapDiv = document.createElement("div");
    mapDiv.className = "item-map";
    mapDiv.id = `map-${item.id}`;
    card.appendChild(mapDiv);
  }

  return { card, mapDiv };
}

// Load OPEN items from Java Servlet + MySQL (optional search keyword)
window.loadItems = async function (searchQuery) {
  const lostContainer = document.getElementById("lostItemsList");
  const foundContainer = document.getElementById("foundItemsList");
  const columnsRoot = document.getElementById("columns-root");
  if (columnsRoot) columnsRoot.innerHTML = "";

  const activeQuery = typeof searchQuery === "string"
    ? searchQuery.trim()
    : (document.getElementById("searchInput")?.value || "").trim();

  clearItemMaps();
  if (lostContainer) lostContainer.innerHTML = "";
  if (foundContainer) foundContainer.innerHTML = "";

  const url = activeQuery
    ? `api/items?q=${encodeURIComponent(activeQuery)}`
    : "api/items";

  const seq = ++loadSeq;
  try {
    const res = await fetch(url, {
      method: "GET",
      credentials: "same-origin",
      headers: { "Accept": "application/json" }
    });
    const data = await res.json().catch(() => ({}));
    if (seq !== loadSeq) return;

    if (!res.ok) {
      showToast(data.error || "Failed to load items.", "error");
      appendEmptyMessage(lostContainer, "Unable to load lost items.");
      appendEmptyMessage(foundContainer, "Unable to load found items.");
      return;
    }

    const items = Array.isArray(data.items) ? data.items : [];
    const pendingMaps = [];
    let lostCount = 0;
    let foundCount = 0;

    items.forEach(item => {
      const { card, mapDiv } = buildItemCard(item);
      if (item.itemType === "LOST") {
        if (lostContainer) lostContainer.appendChild(card);
        lostCount++;
      } else {
        if (foundContainer) foundContainer.appendChild(card);
        foundCount++;
      }
      if (mapDiv) {
        pendingMaps.push({ el: mapDiv, lat: item.latitude, lng: item.longitude });
      }
    });

    if (lostCount === 0) appendEmptyMessage(lostContainer, "No lost items found.");
    if (foundCount === 0) appendEmptyMessage(foundContainer, "No found items found.");

    if (pendingMaps.length > 0 && typeof L !== "undefined") {
      setTimeout(() => {
        pendingMaps.forEach(({ el, lat, lng }) => {
          if (!document.body.contains(el)) return;
          const map = L.map(el, {
            zoomControl: false,
            dragging: false,
            scrollWheelZoom: false,
            doubleClickZoom: false,
            boxZoom: false,
            keyboard: false
          }).setView([lat, lng], 15);

          L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
            attribution: '© OpenStreetMap'
          }).addTo(map);

          L.marker([lat, lng]).addTo(map);
          itemMaps.push(map);
        });
      }, 100);
    }
  } catch (err) {
    showToast("Network error while loading items.", "error");
    appendEmptyMessage(lostContainer, "Unable to load lost items.");
    appendEmptyMessage(foundContainer, "Unable to load found items.");
  }
};

// Debounced backend search for search input
window.filterItems = function () {
  const searchText = (document.getElementById("searchInput")?.value || "").trim();
  clearTimeout(searchTimer);
  searchTimer = setTimeout(() => {
    window.loadItems(searchText);
  }, 250);
};

// Shared item submission handler -> POST api/items (multipart/form-data + CSRF)
async function submitItem(itemType) {
  const isLost = itemType === "LOST";
  const prefix = isLost ? "lost" : "found";
  const msgId = isLost ? "lost-msg" : "found-msg";
  const submitBtnId = isLost ? "submit-lost" : "submit-found";
  const imageInputId = isLost ? "lostImage" : "foundImage";

  if (!currentUser) {
    showToast("Please login first.", "error");
    showSection('auth');
    return;
  }

  const title = (document.getElementById(`${prefix}-item`)?.value || "").trim();
  const category = (document.getElementById(`${prefix}-category`)?.value || "").trim();
  const location = (document.getElementById(`${prefix}-location`)?.value || "").trim();
  const description = (document.getElementById(`${prefix}-desc`)?.value || "").trim();
  const contact = (document.getElementById(`${prefix}-contact`)?.value || "").trim();
  const imageInput = document.getElementById(imageInputId);
  const imageFile = imageInput?.files?.[0] || null;
  const lat = isLost ? lostLat : foundLat;
  const lng = isLost ? lostLng : foundLng;

  if (!title || !category || !location || !contact) {
    setFormMessage(msgId, "Please fill all required fields.", "error");
    return;
  }
  if (lat === null || lng === null) {
    setFormMessage(msgId, `Please select the exact ${prefix} location on the map.`, "error");
    return;
  }
  if (imageFile && imageFile.size > 5 * 1024 * 1024) {
    setFormMessage(msgId, "Image must be 5 MB or smaller.", "error");
    return;
  }

  const formData = new FormData();
  formData.append("itemType", itemType);
  formData.append("title", title);
  formData.append("category", category);
  formData.append("location", location);
  formData.append("contact", contact);
  formData.append("description", description);
  formData.append("latitude", String(lat));
  formData.append("longitude", String(lng));
  if (imageFile) {
    formData.append("image", imageFile);
  }

  const submitBtn = document.getElementById(submitBtnId);
  if (submitBtn) submitBtn.disabled = true;
  setFormMessage(msgId, "Submitting report...");

  try {
    const token = await ensureCsrfToken();
    const res = await fetch("api/items", {
      method: "POST",
      credentials: "same-origin",
      headers: {
        "Accept": "application/json",
        "X-CSRF-Token": token || ""
      },
      body: formData
    });

    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      if (res.status === 401) {
        currentUser = null;
        updateAuthUI();
        showSection('auth');
      }
      const errMsg = data.error || "Error saving item report.";
      setFormMessage(msgId, errMsg, "error");
      showToast(errMsg, "error");
      return;
    }

    const successMsg = `${isLost ? "Lost" : "Found"} item reported successfully!`;
    setFormMessage(msgId, successMsg, "success");
    showToast(successMsg, "success");

    // Reset form fields and map pin ONLY after confirmed save
    ["item", "category", "location", "desc", "contact"].forEach(suffix => {
      const el = document.getElementById(`${prefix}-${suffix}`);
      if (el) el.value = "";
    });
    if (imageInput) imageInput.value = "";

    if (isLost) {
      lostLat = null;
      lostLng = null;
      if (lostMarker && lostMap) {
        lostMap.removeLayer(lostMarker);
        lostMarker = null;
      }
    } else {
      foundLat = null;
      foundLng = null;
      if (foundMarker && foundMap) {
        foundMap.removeLayer(foundMarker);
        foundMarker = null;
      }
    }
  } catch (error) {
    setFormMessage(msgId, "Network error saving item report.", "error");
    showToast("Network error saving item report.", "error");
  } finally {
    if (submitBtn) submitBtn.disabled = false;
  }
}

window.submitLost = () => submitItem("LOST");
window.submitFound = () => submitItem("FOUND");

// ============ NAVIGATION ============

// Show section
function showSection(sectionId) {
  const sections = document.querySelectorAll('.section');
  sections.forEach(s => s.classList.add('hidden'));
  const el = document.getElementById(sectionId);
  if (!el) return;
  el.classList.remove('hidden');
  // Initialize maps when sections open (guarded against async geolocation)
  if (sectionId === 'lost') {
    setTimeout(() => {
      initLostMap();
      if (lostMap) lostMap.invalidateSize();
    }, 300);
  }

  if (sectionId === 'found') {
    setTimeout(() => {
      initFoundMap();
      if (foundMap) foundMap.invalidateSize();
    }, 300);
  }

  if (sectionId === 'view') {
    window.loadItems();
  }

  // animate
  el.classList.add('fade-in');
  setTimeout(() => el.classList.remove('fade-in'), 380);

  // nav active
  const navBtns = document.querySelectorAll('.nav-link');
  navBtns.forEach(btn => {
    btn.classList.remove('active');
    try {
      const onclick = btn.getAttribute('onclick') || '';
      if (onclick.includes(`'${sectionId}'`)) btn.classList.add('active');
    } catch (e) { }
  });
}

// Expose globals
window.showSection = showSection;

// ============ AUTHENTICATION-BASED ACCESS CONTROL ============

// Protected section access function
window.openProtectedSection = function(sectionId) {
  // Check if user is authenticated
  if (!currentUser) {
    // User is NOT logged in
    showToast("Please login or signup to continue", "error");
    showSection('auth');
    return;
  }

  // User IS logged in - allow access
  showSection(sectionId);
};

// ============ CLAIMS & APPROVAL (JAVA API) ============

function formatApiError(res, data, fallback) {
  if (data && typeof data.error === "string" && data.error.trim()) {
    return data.error.trim();
  }
  return `${fallback} (HTTP ${res.status})`;
}

window.loadItemClaims = async function (itemId, panelEl) {
  if (!currentUser) {
    showToast("Please login first.", "error");
    showSection('auth');
    return;
  }
  if (!panelEl) return;

  panelEl.textContent = "";
  const loadingEl = document.createElement("p");
  loadingEl.style.fontSize = "13px";
  loadingEl.textContent = "Loading claims...";
  panelEl.appendChild(loadingEl);

  try {
    const res = await fetch(`api/claims?itemId=${encodeURIComponent(String(itemId))}`, {
      method: "GET",
      credentials: "same-origin",
      headers: { "Accept": "application/json" }
    });
    const data = await res.json().catch(() => ({}));
    panelEl.textContent = "";

    if (!res.ok) {
      if (res.status === 401) {
        currentUser = null;
        updateAuthUI();
        showSection('auth');
      }
      const errP = document.createElement("p");
      errP.style.fontSize = "13px";
      errP.textContent = formatApiError(res, data, "Failed to load claims");
      panelEl.appendChild(errP);
      return;
    }

    const claims = Array.isArray(data.claims) ? data.claims : [];
    if (claims.length === 0) {
      const emptyP = document.createElement("p");
      emptyP.style.fontSize = "13px";
      emptyP.textContent = "No pending claims yet.";
      panelEl.appendChild(emptyP);
      return;
    }

    claims.forEach(claim => {
      const row = document.createElement("div");
      row.style.display = "flex";
      row.style.flexDirection = "column";
      row.style.gap = "6px";
      row.style.padding = "8px 0";
      row.style.borderTop = "1px solid #e2e8f0";

      const info = document.createElement("p");
      info.style.fontSize = "13px";
      info.style.margin = "0";
      const timeLabel = timeAgo(claim.createdAt);
      info.textContent = timeLabel
        ? `Claim by ${claim.claimantName || "User"} (${claim.status}) • ${timeLabel}`
        : `Claim by ${claim.claimantName || "User"} (${claim.status})`;
      row.appendChild(info);

      const actions = document.createElement("div");
      actions.style.display = "flex";
      actions.style.gap = "8px";

      const approveBtn = document.createElement("button");
      approveBtn.type = "button";
      approveBtn.className = "btn btn-primary";
      approveBtn.style.padding = "6px 12px";
      approveBtn.style.fontSize = "13px";
      approveBtn.textContent = "Approve";
      approveBtn.addEventListener("click", () => {
        window.approveClaim(claim.id, itemId, panelEl, approveBtn, rejectBtn);
      });

      const rejectBtn = document.createElement("button");
      rejectBtn.type = "button";
      rejectBtn.className = "btn btn-secondary";
      rejectBtn.style.padding = "6px 12px";
      rejectBtn.style.fontSize = "13px";
      rejectBtn.textContent = "Reject";
      rejectBtn.addEventListener("click", () => {
        window.rejectClaim(claim.id, itemId, panelEl, approveBtn, rejectBtn);
      });

      actions.appendChild(approveBtn);
      actions.appendChild(rejectBtn);
      row.appendChild(actions);
      panelEl.appendChild(row);
    });
  } catch (err) {
    panelEl.textContent = "";
    const errP = document.createElement("p");
    errP.style.fontSize = "13px";
    errP.textContent = "Network error loading claims.";
    panelEl.appendChild(errP);
  }
};

window.approveClaim = async function (claimId, itemId, panelEl, approveBtn, rejectBtn) {
  if (!currentUser) {
    showToast("Please login first.", "error");
    showSection('auth');
    return;
  }

  if (approveBtn) approveBtn.disabled = true;
  if (rejectBtn) rejectBtn.disabled = true;

  try {
    const token = await ensureCsrfToken();
    const res = await fetch("api/claims/approve", {
      method: "POST",
      credentials: "same-origin",
      headers: {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "X-CSRF-Token": token || ""
      },
      body: JSON.stringify({ claimId })
    });
    const data = await res.json().catch(() => ({}));

    if (!res.ok) {
      if (res.status === 401) {
        currentUser = null;
        updateAuthUI();
        showSection('auth');
      }
      showToast(formatApiError(res, data, "Failed to approve claim"), "error");
      if (panelEl && res.status === 409) {
        await window.loadItemClaims(itemId, panelEl);
      }
      return;
    }

    showToast(data.message || "Claim approved!", "success", 3500);
    await fetchCurrentUser(); // Refresh points badge from MySQL
    await window.loadItems(); // Refresh item list so RESOLVED item is removed
  } catch (err) {
    showToast(`Network error approving claim: ${err?.message || "request failed"}`, "error");
  } finally {
    if (approveBtn) approveBtn.disabled = false;
    if (rejectBtn) rejectBtn.disabled = false;
  }
};

window.rejectClaim = async function (claimId, itemId, panelEl, approveBtn, rejectBtn) {
  if (!currentUser) {
    showToast("Please login first.", "error");
    showSection('auth');
    return;
  }

  if (approveBtn) approveBtn.disabled = true;
  if (rejectBtn) rejectBtn.disabled = true;

  try {
    const token = await ensureCsrfToken();
    const res = await fetch("api/claims/reject", {
      method: "POST",
      credentials: "same-origin",
      headers: {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "X-CSRF-Token": token || ""
      },
      body: JSON.stringify({ claimId })
    });
    const data = await res.json().catch(() => ({}));

    if (!res.ok) {
      if (res.status === 401) {
        currentUser = null;
        updateAuthUI();
        showSection('auth');
      }
      showToast(formatApiError(res, data, "Failed to reject claim"), "error");
      return;
    }

    showToast(data.message || "Claim rejected.", "success");
    if (panelEl) {
      await window.loadItemClaims(itemId, panelEl);
    }
  } catch (err) {
    showToast(`Network error rejecting claim: ${err?.message || "request failed"}`, "error");
  } finally {
    if (approveBtn) approveBtn.disabled = false;
    if (rejectBtn) rejectBtn.disabled = false;
  }
};

window.claimItem = async function (itemId, buttonEl) {
  if (!currentUser) {
    showToast("Please login first.", "error");
    showSection('auth');
    return;
  }

  if (buttonEl) buttonEl.disabled = true;

  try {
    const token = await ensureCsrfToken();
    const res = await fetch("api/claims", {
      method: "POST",
      credentials: "same-origin",
      headers: {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "X-CSRF-Token": token || ""
      },
      body: JSON.stringify({ itemId })
    });
    const data = await res.json().catch(() => ({}));

    if (!res.ok) {
      if (res.status === 401) {
        currentUser = null;
        updateAuthUI();
        showSection('auth');
      }
      showToast(formatApiError(res, data, "Failed to send claim request"), "error");
      return;
    }

    showToast(data.message || "Claim request sent successfully!", "success");
    if (buttonEl) {
      buttonEl.textContent = "Claim Sent";
      buttonEl.disabled = true;
      return;
    }
  } catch (error) {
    showToast(`Network error sending claim request: ${error?.message || "request failed"}`, "error");
  }

  if (buttonEl) buttonEl.disabled = false;
};




document.addEventListener('DOMContentLoaded', () => {
  const submitLostBtn = document.getElementById('submit-lost');
  if (submitLostBtn) submitLostBtn.addEventListener('click', window.submitLost);

  const submitFoundBtn = document.getElementById('submit-found');
  if (submitFoundBtn) submitFoundBtn.addEventListener('click', window.submitFound);

  fetchCurrentUser();
});
