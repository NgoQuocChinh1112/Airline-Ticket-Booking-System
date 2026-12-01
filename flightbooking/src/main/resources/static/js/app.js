const API_BASE = window.location.origin.startsWith('http')
    ? window.location.origin
    : 'http://localhost:3000';

// ==================== VECTOR ICON LIBRARY (LUCIDE-STYLE SVG) ====================
const ICONS = {
    plane: '<path d="M17.8 19.2 16 11l3.5-3.5C21 6 21.5 4 21 3c-1-.5-3 0-4.5 1.5L13 8 4.8 6.2c-.5-.1-.9.1-1.1.5l-.3.5c-.2.5-.1 1 .3 1.3L9 12l-2 3H4l-1 1 3 2 2 3 1-1v-3l3-2 3.5 5.3c.3.4.8.5 1.3.3l.5-.2c.4-.3.6-.7.5-1.2z"/>',
    search: '<circle cx="11" cy="11" r="8"/><path d="m21 21-4.3-4.3"/>',
    swap: '<path d="m16 3 4 4-4 4"/><path d="M20 7H4"/><path d="m8 21-4-4 4-4"/><path d="M4 17h16"/>',
    user: '<path d="M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/>',
    shield: '<path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/>',
    ticket: '<path d="M2 9a3 3 0 0 1 0 6v2a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-2a3 3 0 0 1 0-6V7a2 2 0 0 0-2-2H4a2 2 0 0 0-2 2Z"/><path d="M13 5v2"/><path d="M13 17v2"/><path d="M13 11v2"/>',
    clock: '<circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/>',
    check: '<path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"/><polyline points="22 4 12 14.01 9 11.01"/>',
    alert: '<path d="m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3Z"/><line x1="12" y1="9" x2="12" y2="13"/><line x1="12" y1="17" x2="12.01" y2="17"/>',
    info: '<circle cx="12" cy="12" r="10"/><line x1="12" y1="16" x2="12" y2="12"/><line x1="12" y1="8" x2="12.01" y2="8"/>',
    luggage: '<path d="M6 20h0a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h0"/><path d="M8 18V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v14"/><path d="M10 20h4"/><circle cx="16" cy="20" r="2"/><circle cx="8" cy="20" r="2"/>',
    card: '<rect width="20" height="14" x="2" y="5" rx="2"/><line x1="2" y1="10" x2="22" y2="10"/>',
    printer: '<polyline points="6 9 6 2 18 2 18 9"/><path d="M6 18H4a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2h-2"/><rect width="12" height="8" x="6" y="14"/>',
    refresh: '<path d="M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8"/><path d="M21 3v5h-5"/><path d="M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16"/><path d="M3 21v-5h5"/>',
    plus: '<line x1="12" y1="5" x2="12" y2="19"/><line x1="5" y1="12" x2="19" y2="12"/>',
    trash: '<polyline points="3 6 5 6 21 6"/><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"/>',
    arrowRight: '<line x1="5" y1="12" x2="19" y2="12"/><polyline points="12 5 19 12 12 19"/>',
    chart: '<line x1="18" y1="20" x2="18" y2="10"/><line x1="12" y1="20" x2="12" y2="4"/><line x1="6" y1="20" x2="6" y2="14"/>'
};

function svg(name, sizeClass = '') {
    const px = sizeClass === 'icon-sm' ? 15 : sizeClass === 'icon-lg' ? 22 : 18;
    return `<svg class="icon ${sizeClass}" width="${px}" height="${px}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${ICONS[name] || ''}</svg>`;
}

// ==================== APPLICATION STATE ====================
const state = {
    token: localStorage.getItem('sb_token'),
    user: JSON.parse(localStorage.getItem('sb_user') || 'null'),
    authMode: 'login',
    pendingFlightAfterLogin: null,
    airports: [],
    ancillaries: [],
    ancillaryQuantities: {},
    rawFlights: [],
    airlineFilter: 'ALL',
    timeFilter: 'ALL',
    selectedFlight: null,
    selectedSeats: [],
    seatMapCache: [],
    holdExpiresAt: null,
    countdownTimer: null,
    bookingId: null,
    pnrCode: null,
    paymentCode: null,
    checkoutUrl: null,
    cachedBookings: [],
    adminBookingsCache: []
};

const TAB_ROUTES = {
    booking: 'bookingTab',
    lookup: 'lookupTab',
    'my-bookings': 'myBookingsTab',
    admin: 'adminTab'
};

// ==================== HTTP CLIENT, LOADING & TOAST ====================
async function api(path, method = 'GET', body = null, auth = false) {
    const headers = { 'Content-Type': 'application/json' };
    if (auth && state.token) {
        headers['Authorization'] = 'Bearer ' + state.token;
    }
    const res = await fetch(API_BASE + path, {
        method,
        headers,
        body: body ? JSON.stringify(body) : undefined
    });
    if (res.status === 204) return null;
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
        if (res.status === 401 && auth) {
            logout(false);
            throw new Error('Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại.');
        }
        throw new Error(data.message || `Lỗi hệ thống (${res.status})`);
    }
    return data;
}

async function withButtonLoading(btnOrId, asyncTask) {
    const btn = typeof btnOrId === 'string' ? document.getElementById(btnOrId) : btnOrId;
    if (btn) {
        btn.classList.add('is-loading');
        btn.disabled = true;
    }
    try {
        return await asyncTask();
    } finally {
        if (btn) {
            btn.classList.remove('is-loading');
            btn.disabled = false;
        }
    }
}

function notify(message, type = 'info') {
    const container = document.getElementById('toastContainer');
    const iconName = type === 'success' ? 'check' : type === 'error' ? 'alert' : type === 'warning' ? 'clock' : 'info';
    const el = document.createElement('div');
    el.className = `toast-item ${type}`;
    el.innerHTML = `<span style="margin-top:1px;">${svg(iconName, 'icon-sm')}</span><span>${message}</span>`;
    container.appendChild(el);
    setTimeout(() => {
        el.style.opacity = '0';
        el.style.transform = 'translateX(24px)';
        el.style.transition = '0.25s ease';
        setTimeout(() => el.remove(), 250);
    }, 4200);
}

// ==================== CUSTOM CONFIRM DIALOG ====================
function askConfirm({ title, message, confirmText = 'Xác nhận', danger = true }) {
    return new Promise(resolve => {
        const modal = document.getElementById('confirmModal');
        document.getElementById('confirmTitle').textContent = title;
        document.getElementById('confirmMessage').textContent = message;

        const okBtn = document.getElementById('confirmOkBtn');
        const cancelBtn = document.getElementById('confirmCancelBtn');
        okBtn.textContent = confirmText;
        okBtn.className = danger ? 'btn btn-danger' : 'btn btn-primary';

        const cleanup = result => {
            modal.classList.add('hidden');
            okBtn.onclick = null;
            cancelBtn.onclick = null;
            resolve(result);
        };

        okBtn.onclick = () => cleanup(true);
        cancelBtn.onclick = () => cleanup(false);
        modal.classList.remove('hidden');
    });
}

function formatVND(amount) {
    return Number(amount || 0).toLocaleString('vi-VN') + ' đ';
}

// ==================== INITIALIZATION & URL HASH ROUTING ====================
document.addEventListener('DOMContentLoaded', async () => {
    renderAuthHeader();
    buildQuickDateChips();
    setDefaultAdminDate();
    await loadReferenceData();
    await handleInitialRoute();
});

window.addEventListener('hashchange', () => {
    handleInitialRoute(false);
});

async function handleInitialRoute(runDefaultSearch = true) {
    const rawHash = window.location.hash.replace('#', '');
    const targetTabId = TAB_ROUTES[rawHash] || 'bookingTab';

    if ((targetTabId === 'myBookingsTab' || targetTabId === 'adminTab') && !state.token) {
        switchTab('bookingTab', false);
        openAuthModal('login');
        return;
    }

    switchTab(targetTabId, false);
    if (targetTabId === 'bookingTab' && runDefaultSearch) {
        await searchFlights();
    }
}

function switchTab(tabId, updateHash = true) {
    ['bookingTab', 'lookupTab', 'myBookingsTab', 'adminTab'].forEach(id => {
        document.getElementById(id).classList.add('hidden');
        document.getElementById('nav-' + id)?.classList.remove('active');
    });
    document.getElementById(tabId).classList.remove('hidden');
    document.getElementById('nav-' + tabId)?.classList.add('active');

    if (updateHash) {
        const slug = Object.keys(TAB_ROUTES).find(k => TAB_ROUTES[k] === tabId) || 'booking';
        history.replaceState(null, '', '#' + slug);
    }

    if (tabId === 'myBookingsTab') loadMyBookings();
    if (tabId === 'adminTab') loadAdminData();
}

function buildQuickDateChips() {
    const container = document.getElementById('quickDateChips');
    const offsets = [
        { label: 'Hôm nay', days: 0 },
        { label: 'Ngày mai', days: 1 },
        { label: '+2 ngày', days: 2 },
        { label: '+3 ngày', days: 3 },
        { label: '+5 ngày', days: 5 }
    ];

    const dateInput = document.getElementById('date');
    const tomorrow = new Date();
    tomorrow.setDate(tomorrow.getDate() + 1);
    dateInput.value = toLocalDateInput(tomorrow);

    container.innerHTML = offsets.map(o => {
        const d = new Date();
        d.setDate(d.getDate() + o.days);
        const val = toLocalDateInput(d);
        return `<button type="button" class="date-chip ${o.days === 1 ? 'active' : ''}" data-date="${val}" onclick="selectQuickDate('${val}')">${o.label} (${d.getDate()}/${d.getMonth() + 1})</button>`;
    }).join('');
}

function toLocalDateInput(dateObj) {
    const y = dateObj.getFullYear();
    const m = String(dateObj.getMonth() + 1).padStart(2, '0');
    const d = String(dateObj.getDate()).padStart(2, '0');
    return `${y}-${m}-${d}`;
}

function selectQuickDate(dateStr) {
    document.getElementById('date').value = dateStr;
    document.querySelectorAll('.date-chip').forEach(btn => {
        btn.classList.toggle('active', btn.dataset.date === dateStr);
    });
    searchFlights();
}

function setDefaultAdminDate() {
    const el = document.getElementById('admDeparture');
    if (!el) return;
    const d = new Date();
    d.setDate(d.getDate() + 2);
    d.setHours(9, 0, 0, 0);
    el.value = d.toISOString().slice(0, 16);
}

async function loadReferenceData() {
    try {
        state.airports = await api('/flights/airports');
        const options = state.airports
            .map(a => `<option value="${a.code}">${a.code} — ${a.city} (${a.name})</option>`)
            .join('');
        ['source', 'dest', 'admSource', 'admDest'].forEach(id => {
            const el = document.getElementById(id);
            if (el) el.innerHTML = options;
        });
        if (state.airports.some(a => a.code === 'HAN')) {
            document.getElementById('source').value = 'HAN';
            document.getElementById('admSource').value = 'HAN';
        }
        if (state.airports.some(a => a.code === 'SGN')) {
            document.getElementById('dest').value = 'SGN';
            document.getElementById('admDest').value = 'SGN';
        }
    } catch (err) {
        notify('Không thể tải danh sách sân bay: ' + err.message, 'error');
    }

    try {
        state.ancillaries = await api('/ancillaries');
        renderAncillaries();
    } catch (err) {
        console.warn('Không tải được dịch vụ bổ trợ:', err);
    }
}

// ==================== STEPPER & AUTH ====================
function updateStepper(activeStep) {
    for (let i = 1; i <= 4; i++) {
        const el = document.getElementById('step-' + i);
        if (!el) continue;
        el.classList.remove('active', 'done');
        if (i < activeStep) el.classList.add('done');
        else if (i === activeStep) el.classList.add('active');
    }
}

function renderAuthHeader() {
    const authArea = document.getElementById('authArea');
    const myTab = document.getElementById('nav-myBookingsTab');
    const adminTab = document.getElementById('nav-adminTab');

    if (state.token && state.user) {
        const isAdmin = state.user.role === 'ADMIN';
        authArea.innerHTML = `
            <div class="user-chip">
                ${svg('user', 'icon-sm')}
                <span><b>${state.user.fullName || state.user.email}</b></span>
                <span class="role-badge ${isAdmin ? 'admin' : ''}">${state.user.role}</span>
                <button type="button" class="btn btn-secondary btn-sm" style="padding:4px 10px;" onclick="logout(true)">Đăng xuất</button>
            </div>
        `;
        myTab.classList.remove('hidden');
        adminTab.classList.toggle('hidden', !isAdmin);
    } else {
        authArea.innerHTML = `
            <button type="button" class="btn btn-primary btn-sm" onclick="openAuthModal('login')">
                ${svg('user', 'icon-sm')} Đăng nhập / Đăng ký
            </button>
        `;
        myTab.classList.add('hidden');
        adminTab.classList.add('hidden');
    }
}

function openAuthModal(mode = 'login') {
    state.authMode = mode;
    document.getElementById('authModal').classList.remove('hidden');
    syncAuthModalUI();
}

function closeAuthModal() {
    document.getElementById('authModal').classList.add('hidden');
}

function toggleAuthMode() {
    state.authMode = state.authMode === 'login' ? 'register' : 'login';
    syncAuthModalUI();
}

function syncAuthModalUI() {
    const isReg = state.authMode === 'register';
    document.getElementById('authModalTitle').textContent = isReg ? 'Tạo Tài Khoản SkyBooking' : 'Đăng Nhập Tài Khoản';
    document.getElementById('regNameGroup').classList.toggle('hidden', !isReg);
    document.getElementById('authSubmitBtn').textContent = isReg ? 'Đăng Ký Ngay' : 'Đăng Nhập';
    document.getElementById('authSwitchLink').textContent = isReg
        ? 'Đã có tài khoản? Quay lại đăng nhập'
        : 'Chưa có tài khoản? Đăng ký thành viên mới';
}

function fillDemoAccount(type) {
    state.authMode = 'login';
    syncAuthModalUI();
    if (type === 'admin') {
        document.getElementById('authEmail').value = 'admin@skybooking.vn';
        document.getElementById('authPassword').value = 'admin123';
    } else {
        document.getElementById('authEmail').value = 'test@example.com';
        document.getElementById('authPassword').value = '123456';
    }
}

async function submitAuth(e) {
    if (e) e.preventDefault();
    await withButtonLoading('authSubmitBtn', async () => {
        const email = document.getElementById('authEmail').value.trim();
        const password = document.getElementById('authPassword').value;
        const fullName = document.getElementById('authFullName').value.trim();

        try {
            const path = state.authMode === 'register' ? '/auth/register' : '/auth/login';
            const body = state.authMode === 'register' ? { email, password, fullName } : { email, password };
            const data = await api(path, 'POST', body);

            state.token = data.accessToken;
            state.user = {
                userId: data.userId,
                email: data.email,
                fullName: data.fullName,
                role: data.role
            };
            localStorage.setItem('sb_token', state.token);
            localStorage.setItem('sb_user', JSON.stringify(state.user));

            renderAuthHeader();
            closeAuthModal();
            notify(`Chào mừng ${state.user.fullName || state.user.email} quay trở lại!`, 'success');

            if (state.pendingFlightAfterLogin) {
                const flight = state.pendingFlightAfterLogin;
                state.pendingFlightAfterLogin = null;
                await selectFlight(flight);
            }
        } catch (err) {
            notify(err.message, 'error');
        }
    });
}

function logout(showToastMsg = true) {
    stopHoldCountdown();
    state.token = null;
    state.user = null;
    localStorage.removeItem('sb_token');
    localStorage.removeItem('sb_user');
    renderAuthHeader();
    switchTab('bookingTab');
    if (showToastMsg) notify('Bạn đã đăng xuất khỏi hệ thống.', 'info');
}

// ==================== FLIGHT SEARCH & FILTERS ====================
function swapAirports() {
    const src = document.getElementById('source');
    const dst = document.getElementById('dest');
    const tmp = src.value;
    src.value = dst.value;
    dst.value = tmp;
}

function renderFlightSkeletons() {
    const listEl = document.getElementById('flightList');
    document.getElementById('flightResultsSection').classList.remove('hidden');
    listEl.innerHTML = Array.from({ length: 3 }).map(() => `
        <div class="skeleton-card">
            <div>
                <div class="skeleton-line" style="width:65%; margin-bottom:10px;"></div>
                <div class="skeleton-line" style="width:45%; height:11px;"></div>
            </div>
            <div style="display:flex; gap:16px; align-items:center;">
                <div class="skeleton-line" style="width:60px; height:22px;"></div>
                <div class="skeleton-line" style="flex:1; height:4px;"></div>
                <div class="skeleton-line" style="width:60px; height:22px;"></div>
            </div>
            <div style="display:flex; flex-direction:column; align-items:flex-end; gap:8px;">
                <div class="skeleton-line" style="width:110px; height:20px;"></div>
                <div class="skeleton-line" style="width:120px; height:32px;"></div>
            </div>
        </div>
    `).join('');
}

async function searchFlights(btnEl = null) {
    const src = document.getElementById('source').value;
    const dst = document.getElementById('dest').value;
    const date = document.getElementById('date').value;
    const sortBy = document.getElementById('sortBy').value;

    if (!src || !dst || !date) return;
    if (src === dst) {
        notify('Sân bay đi và sân bay đến không được trùng nhau.', 'warning');
        return;
    }

    renderFlightSkeletons();
    await withButtonLoading(btnEl || 'searchFlightsBtn', async () => {
        try {
            const flights = await api(`/flights/search?sourceAirportCode=${src}&destAirportCode=${dst}&departureDate=${date}&sortBy=${sortBy}`);
            state.rawFlights = flights || [];
            state.airlineFilter = 'ALL';
            state.timeFilter = 'ALL';
            updateStepper(1);
            renderFilterToolbar();
            renderFilteredFlights();
        } catch (err) {
            notify(err.message, 'error');
        }
    });
}

function renderFilterToolbar() {
    const airlines = ['ALL', ...new Set(state.rawFlights.map(f => f.airlineName))];
    const airlineContainer = document.getElementById('airlineFilters');
    airlineContainer.innerHTML = airlines.map(a => `
        <button type="button" class="filter-pill ${state.airlineFilter === a ? 'active' : ''}"
                onclick="setAirlineFilter('${a}')">
            ${a === 'ALL' ? 'Tất cả hãng bay' : a}
        </button>
    `).join('');
}

function setAirlineFilter(airline) {
    state.airlineFilter = airline;
    renderFilterToolbar();
    renderFilteredFlights();
}

function setTimeFilter(slot) {
    state.timeFilter = slot;
    document.querySelectorAll('[data-timeslot]').forEach(btn => {
        btn.classList.toggle('active', btn.dataset.timeslot === slot);
    });
    renderFilteredFlights();
}

function renderFilteredFlights() {
    const listEl = document.getElementById('flightList');
    const countEl = document.getElementById('flightResultCount');

    const filtered = state.rawFlights.filter(f => {
        if (state.airlineFilter !== 'ALL' && f.airlineName !== state.airlineFilter) return false;
        if (state.timeFilter !== 'ALL') {
            const hour = new Date(f.departureTime).getHours();
            if (state.timeFilter === 'MORNING' && (hour < 0 || hour >= 12)) return false;
            if (state.timeFilter === 'AFTERNOON' && (hour < 12 || hour >= 18)) return false;
            if (state.timeFilter === 'EVENING' && (hour < 18 || hour > 23)) return false;
        }
        return true;
    });

    countEl.textContent = `Hiển thị ${filtered.length} / ${state.rawFlights.length} chuyến bay khả dụng`;

    if (!filtered.length) {
        listEl.innerHTML = `
            <div class="card" style="text-align:center; padding:44px 20px;">
                <div style="color:var(--muted); margin-bottom:10px;">${svg('plane', 'icon-lg')}</div>
                <div style="font-weight:800; font-size:16px;">Không tìm thấy chuyến bay phù hợp</div>
                <div style="color:var(--muted); font-size:13.5px; margin-top:4px;">Hãy thử chọn ngày bay khác (Hôm nay, Ngày mai, +2, +3, +5 ngày) hoặc đặt lại bộ lọc.</div>
            </div>
        `;
        return;
    }

    listEl.innerHTML = filtered.map(f => {
        const depDate = new Date(f.departureTime);
        const arrDate = new Date(f.arrivalTime);
        const depStr = depDate.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' });
        const arrStr = arrDate.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' });
        const diffMins = Math.max(30, Math.round((arrDate - depDate) / 60000));
        const durationText = `${Math.floor(diffMins / 60)}h ${String(diffMins % 60).padStart(2, '0')}m`;

        let dotClass = 'vna';
        if (f.airlineName.toLowerCase().includes('vietjet')) dotClass = 'vietjet';
        else if (f.airlineName.toLowerCase().includes('bamboo')) dotClass = 'bamboo';

        const encodedFlight = encodeURIComponent(JSON.stringify(f));

        return `
            <div class="flight-card">
                <div>
                    <div class="airline-badge">
                        <span class="airline-dot ${dotClass}"></span>
                        <span>${f.airlineName}</span>
                    </div>
                    <div style="font-size:12.5px; color:var(--muted);">
                        Số hiệu: <b class="mono" style="color:var(--text)">${f.flightNumber}</b> • ${f.aircraft}
                    </div>
                    <div style="font-size:12px; color:var(--muted); margin-top:4px;">
                        Ghế trống: <b style="color:${f.availableSeats < 10 ? 'var(--danger)' : 'var(--success)'}">${f.availableSeats}/${f.totalSeats}</b>
                    </div>
                </div>

                <div class="timeline-box">
                    <div class="time-point">
                        <div class="time-big mono">${depStr}</div>
                        <div class="airport-sub">${f.sourceCode} (${f.sourceCity})</div>
                    </div>
                    <div class="flight-arc">
                        <div class="arc-duration">${durationText}</div>
                        <div class="arc-line">
                            <span class="arc-plane">${svg('plane', 'icon-sm')}</span>
                        </div>
                        <div class="arc-type">Bay thẳng</div>
                    </div>
                    <div class="time-point">
                        <div class="time-big mono">${arrStr}</div>
                        <div class="airport-sub">${f.destCode} (${f.destCity})</div>
                    </div>
                </div>

                <div class="price-action-box">
                    <div style="font-size:11px; color:var(--muted); font-weight:700;">GIÁ KHỞI ĐIỂM / KHÁCH</div>
                    <div class="price-amount">${formatVND(f.price)}</div>
                    <button type="button" class="btn btn-primary btn-sm" onclick="handleSelectFlight('${encodedFlight}')">
                        Chọn Chuyến ${svg('arrowRight', 'icon-sm')}
                    </button>
                </div>
            </div>
        `;
    }).join('');
}

async function handleSelectFlight(encodedFlight) {
    const flight = JSON.parse(decodeURIComponent(encodedFlight));
    if (!state.token) {
        state.pendingFlightAfterLogin = flight;
        openAuthModal('login');
        notify('Vui lòng đăng nhập để chọn ghế và giữ chỗ trong 15 phút.', 'info');
        return;
    }
    await selectFlight(flight);
}

async function selectFlight(flight) {
    stopHoldCountdown();
    state.selectedFlight = flight;
    state.selectedSeats = [];
    state.ancillaryQuantities = {};

    document.getElementById('selectedFlightHeader').innerHTML =
        `<span class="mono">${flight.flightNumber}</span> • ${flight.sourceCode} → ${flight.destCode} (${flight.airlineName})`;

    document.getElementById('seatAndCheckoutSection').classList.remove('hidden');
    document.getElementById('paymentSection').classList.add('hidden');
    updateStepper(2);

    renderAncillaries();
    renderPassengerForm();
    await loadSeatMap();

    document.getElementById('seatAndCheckoutSection').scrollIntoView({ behavior: 'smooth' });
}

// ==================== SEAT MAP (SMOOTH IN-PLACE UPDATE & AIRCRAFT ZONES) ====================
async function loadSeatMap() {
    const cabin = document.getElementById('seatCabin');
    cabin.innerHTML = '<div style="text-align:center; padding:32px; color:var(--muted); font-size:13px;">Đang đồng bộ sơ đồ ghế...</div>';

    try {
        const seats = await api(`/flights/${state.selectedFlight.id}/seats`, 'GET', null, true);
        state.seatMapCache = seats;

        const rows = {};
        seats.forEach(s => {
            const rowNum = parseInt(s.seatNumber.replace(/[A-Z]/g, ''), 10);
            if (!rows[rowNum]) rows[rowNum] = [];
            rows[rowNum].push(s);
        });

        let html = `
            <div class="col-headers">
                <span>A</span><span>B</span><span>C</span>
                <span></span>
                <span>D</span><span>E</span><span>F</span>
            </div>
        `;

        const sortedRowNums = Object.keys(rows).map(Number).sort((a, b) => a - b);
        sortedRowNums.forEach(rowNum => {
            if (rowNum === 1) {
                html += `<div class="cabin-divider business">Khoang Thương Gia • Business Class</div>`;
            } else if (rowNum === 3) {
                html += `
                    <div class="exit-row-bar">
                        <span class="exit-tag">◀ EXIT</span>
                        <span style="color:var(--muted); font-weight:700;">LỐI THOÁT HIỂM</span>
                        <span class="exit-tag">EXIT ▶</span>
                    </div>
                    <div class="cabin-divider economy">Khoang Phổ Thông • Economy Class</div>
                `;
            }

            const isWingRow = rowNum >= 4 && rowNum <= 7;
            const rowSeats = rows[rowNum];
            html += `<div class="seat-row ${isWingRow ? 'wing-row' : ''}">`;

            ['A', 'B', 'C', 'AISLE', 'D', 'E', 'F'].forEach(col => {
                if (col === 'AISLE') {
                    html += `<div class="aisle-label">${rowNum}</div>`;
                    return;
                }
                const s = rowSeats.find(item => item.seatNumber.endsWith(col));
                if (!s) {
                    html += `<div></div>`;
                    return;
                }
                const status = (s.status || '').toLowerCase();
                const isSelected = state.selectedSeats.some(sel => sel.id === s.id);
                const cls = `seat ${status} ${s.seatClass === 'BUSINESS' ? 'business' : ''} ${isSelected ? 'selected' : ''}`;
                const shortPrice = Math.round(Number(s.price) / 1000).toLocaleString('vi-VN') + 'k';

                html += `
                    <div id="seat-node-${s.id}"
                         class="${cls}"
                         onmouseenter="inspectSeat('${s.id}')"
                         onclick="onSeatClick('${s.id}')">
                        <span class="seat-num">${s.seatNumber}</span>
                        <span class="seat-price-tag">${shortPrice}</span>
                    </div>
                `;
            });
            html += `</div>`;
        });

        cabin.innerHTML = html;
    } catch (err) {
        notify(err.message, 'error');
    }
}

function syncSeatNodeVisual(seatId, newStatus, isSelected) {
    const node = document.getElementById(`seat-node-${seatId}`);
    const s = state.seatMapCache.find(item => item.id === seatId);
    if (!node || !s) return;
    s.status = newStatus;
    const statusCls = newStatus.toLowerCase();
    node.className = `seat ${statusCls} ${s.seatClass === 'BUSINESS' ? 'business' : ''} ${isSelected ? 'selected' : ''}`;
}

function inspectSeat(seatId) {
    const s = state.seatMapCache.find(item => item.id === seatId);
    if (!s) return;
    const inspector = document.getElementById('fareInspector');
    inspector.innerHTML = `
        <div style="display:flex; justify-content:space-between; align-items:center; margin-bottom:6px;">
            <strong style="color:var(--navy-900);">Ghế ${s.seatNumber} • Hạng ${s.seatClass}</strong>
            <strong class="mono" style="color:var(--primary-hover);">${formatVND(s.price)}</strong>
        </div>
        <div style="color:var(--text-secondary); line-height:1.55;">
            Xách tay: <b>${s.handBaggage}</b> • Ký gửi: <b>${s.checkedBaggage}</b><br>
            Đổi ngày bay: <b>${s.allowDateChange ? 'Cho phép' : 'Không'}</b> • Hoàn vé: <b>${s.allowRefund ? 'Được hoàn tiền' : 'Không hoàn tiền'}</b><br>
            <span style="color:var(--muted); font-size:11.5px;">${s.fareNote}</span>
        </div>
    `;
}

async function onSeatClick(seatId) {
    const s = state.seatMapCache.find(item => item.id === seatId);
    if (!s) return;
    inspectSeat(seatId);

    const alreadySelected = state.selectedSeats.some(sel => sel.id === seatId);
    if (alreadySelected) {
        try {
            await api(`/bookings/${state.selectedFlight.id}/seats/${seatId}/hold`, 'DELETE', null, true);
            state.selectedSeats = state.selectedSeats.filter(item => item.id !== seatId);
            syncSeatNodeVisual(seatId, 'AVAILABLE', false);

            if (state.selectedSeats.length === 0) {
                stopHoldCountdown();
                updateStepper(2);
            }
            notify(`Đã nhả giữ chỗ ghế ${s.seatNumber}.`, 'info');
            renderPassengerForm();
        } catch (err) {
            notify(err.message, 'error');
        }
        return;
    }

    if ((s.status || '').toLowerCase() !== 'available') {
        notify(`Ghế ${s.seatNumber} hiện không khả dụng.`, 'warning');
        return;
    }

    try {
        const heldSeat = await api('/bookings/hold-seat', 'POST', {
            flightId: state.selectedFlight.id,
            seatId: s.id
        }, true);

        state.selectedSeats.push({
            id: s.id,
            seatNumber: s.seatNumber,
            price: Number(s.price),
            seatClass: s.seatClass
        });
        syncSeatNodeVisual(seatId, 'HELD', true);

        if (!state.holdExpiresAt) {
            const expiry = heldSeat?.heldUntil
                ? new Date(heldSeat.heldUntil).getTime()
                : Date.now() + 15 * 60 * 1000;
            startHoldCountdown(expiry);
        }

        updateStepper(3);
        notify(`Đã khóa giữ ghế ${s.seatNumber} (${s.seatClass}) trong 15 phút.`, 'success');
        renderPassengerForm();
    } catch (err) {
        notify(err.message, 'error');
    }
}

function startHoldCountdown(expiresAtMs) {
    stopHoldCountdown();
    state.holdExpiresAt = expiresAtMs;
    const banner = document.getElementById('holdCountdownBanner');
    const timerText = document.getElementById('holdTimerText');
    banner.classList.remove('hidden', 'warning', 'danger');

    const tick = () => {
        const diff = Math.max(0, Math.floor((state.holdExpiresAt - Date.now()) / 1000));
        const mins = String(Math.floor(diff / 60)).padStart(2, '0');
        const secs = String(diff % 60).padStart(2, '0');
        timerText.textContent = `${mins}:${secs}`;

        if (diff <= 60) banner.classList.add('danger');
        else if (diff <= 180) banner.classList.add('warning');

        if (diff === 0) {
            stopHoldCountdown();
            state.selectedSeats = [];
            renderPassengerForm();
            loadSeatMap();
            notify('Hết thời gian giữ ghế 15 phút. Vui lòng chọn lại ghế!', 'error');
        }
    };

    tick();
    state.countdownTimer = setInterval(tick, 1000);
}

function stopHoldCountdown() {
    if (state.countdownTimer) {
        clearInterval(state.countdownTimer);
        state.countdownTimer = null;
    }
    state.holdExpiresAt = null;
    document.getElementById('holdCountdownBanner')?.classList.add('hidden');
}

// ==================== PASSENGERS, ANCILLARIES & INVOICE ====================
function renderAncillaries() {
    const container = document.getElementById('ancillariesList');
    if (!container) return;
    if (!state.ancillaries.length) {
        container.innerHTML = '<div style="color:var(--muted); font-size:13px;">Chưa có dịch vụ bổ trợ.</div>';
        return;
    }

    container.innerHTML = state.ancillaries.map(item => {
        const qty = state.ancillaryQuantities[item.id] || 0;
        return `
            <div class="anc-item ${qty > 0 ? 'selected' : ''}">
                <div>
                    <div style="font-weight:700; font-size:13px;">${item.name}</div>
                    <div style="font-size:11.5px; color:var(--muted); margin:2px 0;">${item.description || ''}</div>
                    <div class="mono" style="font-size:12px; font-weight:700; color:var(--primary-hover);">+${formatVND(item.price)}</div>
                </div>
                <div class="qty-control">
                    <button type="button" class="qty-btn" onclick="updateAncillaryQty('${item.id}', -1)">−</button>
                    <span class="mono" style="min-width:18px; text-align:center; font-weight:700;">${qty}</span>
                    <button type="button" class="qty-btn" onclick="updateAncillaryQty('${item.id}', 1)">+</button>
                </div>
            </div>
        `;
    }).join('');
    recalcInvoice();
}

function updateAncillaryQty(itemId, delta) {
    const next = Math.max(0, (state.ancillaryQuantities[itemId] || 0) + delta);
    state.ancillaryQuantities[itemId] = next;
    renderAncillaries();
}

function renderPassengerForm() {
    const container = document.getElementById('passengerForm');
    if (!state.selectedSeats.length) {
        container.innerHTML = `
            <div style="text-align:center; padding:18px; color:var(--muted); font-size:13px; border:1px dashed var(--border-strong); border-radius:8px;">
                Nhấn chọn ghế trên sơ đồ máy bay bên trái để nhập thông tin hành khách.
            </div>
        `;
        recalcInvoice();
        return;
    }

    container.innerHTML = state.selectedSeats.map((s, idx) => `
        <div class="passenger-card">
            <div class="passenger-card-head">
                <span>Hành khách #${idx + 1} • Ghế <b class="mono">${s.seatNumber}</b> (${s.seatClass})</span>
                <span class="mono">${formatVND(s.price)}</span>
            </div>
            <div class="passenger-inputs">
                <input placeholder="Họ và tên (in hoa không dấu)" data-pax="fullName" data-idx="${idx}"
                       value="${idx === 0 && state.user?.fullName ? state.user.fullName : 'NGUYEN VAN AN'}">
                <input placeholder="Số CCCD / Hộ chiếu" data-pax="passport" data-idx="${idx}"
                       value="0010950088${idx + 1}">
                <input type="date" data-pax="dob" data-idx="${idx}" value="1995-05-15">
            </div>
        </div>
    `).join('');

    recalcInvoice();
}

function recalcInvoice() {
    const seatSubtotal = state.selectedSeats.reduce((sum, s) => sum + s.price, 0);
    const ancSubtotal = state.ancillaries.reduce((sum, item) => {
        return sum + (state.ancillaryQuantities[item.id] || 0) * Number(item.price);
    }, 0);

    document.getElementById('seatCountLabel').textContent = state.selectedSeats.length;
    document.getElementById('seatSubtotalText').textContent = formatVND(seatSubtotal);
    document.getElementById('ancSubtotalText').textContent = formatVND(ancSubtotal);
    document.getElementById('grandTotalText').textContent = formatVND(seatSubtotal + ancSubtotal);
}

// ==================== BOOKING & PAYMENT ====================
async function createBooking(btnEl) {
    if (!state.selectedSeats.length) {
        notify('Vui lòng chọn ít nhất 1 ghế trước khi tạo đơn.', 'warning');
        return;
    }

    const passengers = state.selectedSeats.map((_, idx) => ({
        fullName: document.querySelector(`[data-pax="fullName"][data-idx="${idx}"]`).value.trim(),
        passportNumber: document.querySelector(`[data-pax="passport"][data-idx="${idx}"]`).value.trim(),
        dob: document.querySelector(`[data-pax="dob"][data-idx="${idx}"]`).value
    }));

    if (passengers.some(p => !p.fullName || !p.passportNumber || !p.dob)) {
        notify('Vui lòng điền đầy đủ họ tên, số giấy tờ và ngày sinh của tất cả hành khách.', 'warning');
        return;
    }

    const ancillaries = Object.entries(state.ancillaryQuantities)
        .filter(([_, quantity]) => quantity > 0)
        .map(([ancillaryItemId, quantity]) => ({ ancillaryItemId, quantity }));

    await withButtonLoading(btnEl, async () => {
        try {
            const booking = await api('/bookings', 'POST', {
                flightId: state.selectedFlight.id,
                seatIds: state.selectedSeats.map(s => s.id),
                passengers,
                ancillaries
            }, true);

            const payment = await api('/payments', 'POST', { bookingId: booking.id }, true);

            state.bookingId = booking.id;
            state.pnrCode = booking.pnrCode;
            state.paymentCode = payment.paymentCode;
            state.checkoutUrl = payment.checkoutUrl;

            document.getElementById('payPnrText').textContent = booking.pnrCode || 'N/A';
            document.getElementById('payCodeText').textContent = payment.paymentCode;
            document.getElementById('payAmountText').textContent = formatVND(booking.totalPrice);

            document.getElementById('paymentSection').classList.remove('hidden');
            updateStepper(4);
            notify(`Đã tạo hồ sơ đặt chỗ ${booking.pnrCode}! Vui lòng hoàn tất thanh toán.`, 'success');
            document.getElementById('paymentSection').scrollIntoView({ behavior: 'smooth' });
        } catch (err) {
            notify(err.message, 'error');
        }
    });
}

function goToVnPay() {
    if (!state.checkoutUrl) {
        notify('Chưa cấu hình khóa VNPay Sandbox trên server. Hãy dùng nút Thanh toán giả lập.', 'warning');
        return;
    }
    window.location.assign(state.checkoutUrl);
}

async function completeSandboxPayment(btnEl) {
    if (!state.paymentCode) return;
    await withButtonLoading(btnEl, async () => {
        try {
            await api(`/payments/${encodeURIComponent(state.paymentCode)}/sandbox/complete`, 'POST', null, true);
            stopHoldCountdown();
            notify(`Thanh toán thành công! Vé điện tử PNR ${state.pnrCode} đã được phát hành.`, 'success');

            const pnrToOpen = state.pnrCode;
            state.selectedSeats = [];
            renderPassengerForm();
            await loadSeatMap();
            await searchFlights();

            if (pnrToOpen && state.user?.email) {
                const ticket = await api(`/bookings/lookup?pnr=${encodeURIComponent(pnrToOpen)}&email=${encodeURIComponent(state.user.email)}`);
                openTicketModal(ticket);
            }
        } catch (err) {
            notify(err.message, 'error');
        }
    });
}

async function cancelCurrentBooking(btnEl) {
    if (!state.bookingId) return;
    const confirmed = await askConfirm({
        title: 'Hủy hồ sơ giữ chỗ?',
        message: 'Các ghế bạn đang giữ sẽ được hoàn trả về kho vé trống ngay lập tức.',
        confirmText: 'Đồng ý hủy',
        danger: true
    });
    if (!confirmed) return;

    await withButtonLoading(btnEl, async () => {
        try {
            await api(`/bookings/${state.bookingId}/cancel`, 'POST', null, true);
            stopHoldCountdown();
            state.selectedSeats = [];
            document.getElementById('paymentSection').classList.add('hidden');
            updateStepper(2);
            renderPassengerForm();
            await loadSeatMap();
            await searchFlights();
            notify('Đã hủy đơn đặt chỗ và hoàn trả ghế trống.', 'info');
        } catch (err) {
            notify(err.message, 'error');
        }
    });
}

// ==================== MY BOOKINGS & PNR LOOKUP ====================
async function loadMyBookings() {
    const container = document.getElementById('myBookingsList');
    container.innerHTML = '<div class="skeleton-line" style="width:100%; height:90px; margin-bottom:12px;"></div>'.repeat(2);

    try {
        const bookings = await api('/bookings/my-bookings', 'GET', null, true);
        state.cachedBookings = bookings;

        if (!bookings.length) {
            container.innerHTML = `
                <div style="text-align:center; padding:40px 20px; color:var(--muted);">
                    <div style="margin-bottom:8px;">${svg('ticket', 'icon-lg')}</div>
                    <b>Bạn chưa có lịch sử đặt vé nào.</b>
                </div>
            `;
            return;
        }

        container.innerHTML = bookings.map((b, idx) => `
            <div class="flight-card" style="grid-template-columns: 1.6fr 1fr; align-items:start;">
                <div>
                    <div style="display:flex; align-items:center; gap:8px; flex-wrap:wrap; margin-bottom:8px;">
                        <span class="mono" style="background:var(--navy-900); color:#fff; padding:3px 9px; border-radius:6px; font-weight:800; font-size:12px;">
                            PNR: ${b.pnrCode || 'N/A'}
                        </span>
                        <span class="pill pill-${b.status}">${b.status}</span>
                        <span class="pill pill-${b.paymentStatus || 'PENDING'}">TT: ${b.paymentStatus || 'CHƯA TẠO'}</span>
                    </div>
                    <div style="font-size:16px; font-weight:800; color:var(--navy-900);">
                        [${b.airlineName}] ${b.flightNumber}: ${b.sourceCity} (${b.sourceCode}) → ${b.destCity} (${b.destCode})
                    </div>
                    <div style="font-size:13px; color:var(--text-secondary); margin-top:6px;">
                        Khởi hành: <b>${new Date(b.departureTime).toLocaleString('vi-VN')}</b> • Ghế: <b class="mono">${b.seats.join(', ')}</b>
                    </div>
                    <div style="font-size:12.5px; color:var(--muted); margin-top:4px;">
                        Hành khách: ${b.passengers.join(' | ')}
                    </div>
                    ${b.ancillaries?.length ? `<div style="font-size:12px; color:var(--primary-hover); margin-top:4px; font-weight:600;">Dịch vụ: ${b.ancillaries.join(', ')}</div>` : ''}
                </div>

                <div style="text-align:right; display:flex; flex-direction:column; gap:8px; align-items:flex-end;">
                    <div class="mono" style="font-size:20px; font-weight:800; color:var(--primary-hover);">${formatVND(b.totalPrice)}</div>
                    <div style="display:flex; gap:8px; flex-wrap:wrap; justify-content:flex-end;">
                        <button type="button" class="btn btn-secondary btn-sm" onclick="openTicketModalByIdx(${idx})">
                            ${svg('ticket', 'icon-sm')} Thẻ Lên Máy Bay
                        </button>
                        ${(b.status === 'PENDING' || (b.status === 'CONFIRMED' && b.allowRefund))
                            ? `<button type="button" class="btn btn-danger btn-sm" onclick="cancelUserBooking('${b.id}', '${b.pnrCode || ''}', '${b.status}')">Hủy & Hoàn vé</button>`
                            : ''}
                    </div>
                </div>
            </div>
        `).join('');
    } catch (err) {
        container.innerHTML = `<div style="color:var(--danger);">${err.message}</div>`;
    }
}

async function cancelUserBooking(id, pnr, status) {
    const isPaid = status === 'CONFIRMED';
    const confirmed = await askConfirm({
        title: `Hủy đặt chỗ ${pnr}?`,
        message: isPaid
            ? 'Vé đã thanh toán sẽ được chuyển sang trạng thái chờ Quản trị viên duyệt hoàn tiền về tài khoản của bạn.'
            : 'Hồ sơ chưa thanh toán sẽ bị hủy và giải phóng ghế.',
        confirmText: isPaid ? 'Xác nhận hủy & yêu cầu hoàn tiền' : 'Xác nhận hủy vé',
        danger: true
    });
    if (!confirmed) return;

    try {
        await api(`/bookings/${id}/cancel`, 'POST', null, true);
        notify('Đã xử lý hủy đặt chỗ thành công.', 'success');
        await loadMyBookings();
    } catch (err) {
        notify(err.message, 'error');
    }
}

async function lookupBooking(e) {
    if (e) e.preventDefault();
    const pnr = document.getElementById('lookupPnr').value.trim();
    const email = document.getElementById('lookupEmail').value.trim();
    if (!pnr || !email) {
        notify('Vui lòng nhập đầy đủ mã PNR và email đặt vé.', 'warning');
        return;
    }

    await withButtonLoading('lookupSubmitBtn', async () => {
        try {
            const ticket = await api(`/bookings/lookup?pnr=${encodeURIComponent(pnr)}&email=${encodeURIComponent(email)}`);
            openTicketModal(ticket);
        } catch (err) {
            notify(err.message, 'error');
        }
    });
}

// ==================== IATA BOARDING PASS & REAL QR CODE ====================
function openTicketModalByIdx(idx) {
    openTicketModal(state.cachedBookings[idx]);
}

function openTicketModal(b) {
    document.getElementById('bpAirline').textContent = b.airlineName;
    document.getElementById('bpPnr').textContent = b.pnrCode || 'N/A';
    document.getElementById('bpSrcCode').textContent = b.sourceCode;
    document.getElementById('bpSrcCity').textContent = b.sourceCity;
    document.getElementById('bpDestCode').textContent = b.destCode;
    document.getElementById('bpDestCity').textContent = b.destCity;
    document.getElementById('bpFlightNo').textContent = `${b.flightNumber} • ${b.aircraft}`;
    document.getElementById('bpDeparture').textContent = new Date(b.departureTime).toLocaleString('vi-VN');
    document.getElementById('bpStatus').textContent = `${b.status} (${b.paymentStatus || 'N/A'})`;
    document.getElementById('bpPassengers').innerHTML = b.passengers.join('<br>');
    document.getElementById('bpSeats').textContent = b.seats.join(', ');
    document.getElementById('bpTotal').textContent = formatVND(b.totalPrice);
    document.getElementById('bpAncillaries').textContent = b.ancillaries?.length ? b.ancillaries.join(', ') : 'Không có dịch vụ bổ sung';

    const qrBox = document.getElementById('bpQrCode');
    qrBox.innerHTML = '';
    const qrPayload = `SKYBOOKING|PNR:${b.pnrCode}|FLT:${b.flightNumber}|${b.sourceCode}-${b.destCode}|SEAT:${b.seats.join(',')}`;

    if (typeof QRCode !== 'undefined') {
        new QRCode(qrBox, {
            text: qrPayload,
            width: 76,
            height: 76,
            colorDark: '#0B1F3A',
            colorLight: '#FFFFFF',
            correctLevel: QRCode.CorrectLevel.M
        });
    } else {
        qrBox.innerHTML = `<div class="mono" style="font-size:10px; padding:12px; font-weight:800;">${b.pnrCode}</div>`;
    }

    document.getElementById('ticketModal').classList.remove('hidden');
}

function closeTicketModal() {
    document.getElementById('ticketModal').classList.add('hidden');
}

// ==================== ADMIN PORTAL & ANALYTICS ====================
async function loadAdminData() {
    try {
        const [stats, flights, bookings] = await Promise.all([
            api('/admin/dashboard', 'GET', null, true),
            api('/admin/flights', 'GET', null, true),
            api('/admin/bookings', 'GET', null, true)
        ]);

        state.adminBookingsCache = bookings;

        document.getElementById('adminKpiGrid').innerHTML = `
            <div class="kpi-card">
                <div class="kpi-label">Doanh thu thực thu</div>
                <div class="kpi-val mono" style="color:var(--success)">${formatVND(stats.totalRevenue)}</div>
            </div>
            <div class="kpi-card">
                <div class="kpi-label">Vé đã xuất (Confirmed)</div>
                <div class="kpi-val mono">${stats.confirmedBookings} <span style="font-size:14px; color:var(--muted)">/ ${stats.totalBookings}</span></div>
            </div>
            <div class="kpi-card">
                <div class="kpi-label">Chuyến bay khai thác</div>
                <div class="kpi-val mono">${stats.totalFlights}</div>
            </div>
            <div class="kpi-card">
                <div class="kpi-label">Yêu cầu chờ hoàn tiền</div>
                <div class="kpi-val mono" style="color:${stats.pendingRefunds > 0 ? 'var(--danger)' : 'var(--navy-900)'}">${stats.pendingRefunds}</div>
            </div>
        `;

        renderAdminAnalytics(bookings, flights);

        document.getElementById('adminFlightsBody').innerHTML = flights.map(f => `
            <tr>
                <td><b class="mono">${f.flightNumber}</b></td>
                <td>${f.airlineName}</td>
                <td><b>${f.sourceCode}</b> → <b>${f.destCode}</b></td>
                <td>${new Date(f.departureTime).toLocaleString('vi-VN')}</td>
                <td class="mono">${f.availableSeats}/${f.totalSeats}</td>
                <td class="mono"><b>${formatVND(f.price)}</b></td>
                <td>
                    <button type="button" class="btn btn-danger btn-sm" onclick="adminDeleteFlight('${f.id}', '${f.flightNumber}')">
                        ${svg('trash', 'icon-sm')} Xóa
                    </button>
                </td>
            </tr>
        `).join('');

        renderAdminBookingsTable(bookings);
    } catch (err) {
        notify('Lỗi tải dữ liệu quản trị: ' + err.message, 'error');
    }
}

function renderAdminAnalytics(bookings, flights) {
    const revByAirline = {};
    let totalPaid = 0;

    bookings.filter(b => b.paymentStatus === 'PAID').forEach(b => {
        const amt = Number(b.totalPrice || 0);
        revByAirline[b.airlineName] = (revByAirline[b.airlineName] || 0) + amt;
        totalPaid += amt;
    });

    const airlineBarsEl = document.getElementById('adminRevenueChart');
    const entries = Object.entries(revByAirline).sort((a, b) => b[1] - a[1]);

    if (!entries.length) {
        airlineBarsEl.innerHTML = '<div style="color:var(--muted); font-size:13px;">Chưa có giao dịch thanh toán thành công để thống kê.</div>';
    } else {
        airlineBarsEl.innerHTML = entries.map(([airline, amount]) => {
            const pct = totalPaid > 0 ? Math.round((amount / totalPaid) * 100) : 0;
            return `
                <div class="bar-row">
                    <div class="bar-meta">
                        <span>${airline}</span>
                        <span class="mono">${formatVND(amount)} (${pct}%)</span>
                    </div>
                    <div class="bar-track">
                        <div class="bar-fill" style="width:${pct}%"></div>
                    </div>
                </div>
            `;
        }).join('');
    }

    const totalCapacity = flights.reduce((s, f) => s + (f.totalSeats || 60), 0);
    const totalSold = flights.reduce((s, f) => s + ((f.totalSeats || 60) - (f.availableSeats || 0)), 0);
    const loadFactor = totalCapacity > 0 ? ((totalSold / totalCapacity) * 100).toFixed(1) : '0.0';

    document.getElementById('adminOccupancyChart').innerHTML = `
        <div class="bar-row">
            <div class="bar-meta">
                <span>Hệ số lấp đầy ghế toàn đội bay</span>
                <span class="mono" style="color:var(--primary-hover);">${totalSold} / ${totalCapacity} ghế (${loadFactor}%)</span>
            </div>
            <div class="bar-track">
                <div class="bar-fill" style="width:${Math.min(100, Number(loadFactor))}%; background:var(--success);"></div>
            </div>
        </div>
        <div style="font-size:12.5px; color:var(--muted); margin-top:12px; line-height:1.5;">
            Quy tắc định giá động tự động kích hoạt tăng giá vé khi tỷ lệ lấp đầy chuyến bay vượt ngưỡng <b>70%</b> hoặc đặt sát giờ khởi hành dưới <b>24 giờ</b>.
        </div>
    `;
}

function filterAdminBookings() {
    const q = document.getElementById('adminBookingSearch').value.trim().toLowerCase();
    if (!q) {
        renderAdminBookingsTable(state.adminBookingsCache);
        return;
    }
    const filtered = state.adminBookingsCache.filter(b =>
        (b.pnrCode || '').toLowerCase().includes(q) ||
        (b.userEmail || '').toLowerCase().includes(q) ||
        (b.flightNumber || '').toLowerCase().includes(q)
    );
    renderAdminBookingsTable(filtered);
}

function renderAdminBookingsTable(list) {
    const tbody = document.getElementById('adminBookingsBody');
    if (!list.length) {
        tbody.innerHTML = '<tr><td colspan="8" style="text-align:center; color:var(--muted);">Không có bản ghi phù hợp.</td></tr>';
        return;
    }
    tbody.innerHTML = list.map(b => `
        <tr>
            <td><b class="mono">${b.pnrCode || '-'}</b></td>
            <td>${b.userEmail}</td>
            <td>${b.flightNumber} (${b.sourceCode}→${b.destCode})</td>
            <td class="mono">${b.seats.join(', ')}</td>
            <td class="mono"><b>${formatVND(b.totalPrice)}</b></td>
            <td><span class="pill pill-${b.status}">${b.status}</span></td>
            <td><span class="pill pill-${b.paymentStatus || 'PENDING'}">${b.paymentStatus || '-'}</span></td>
            <td>
                ${b.paymentStatus === 'REFUND_REQUIRED'
                    ? `<button type="button" class="btn btn-success btn-sm" onclick="adminApproveRefund('${b.id}', '${b.pnrCode || ''}')">Duyệt hoàn tiền</button>`
                    : '—'}
            </td>
        </tr>
    `).join('');
}

async function adminCreateFlight(e) {
    if (e) e.preventDefault();
    await withButtonLoading('admCreateFlightBtn', async () => {
        try {
            await api('/admin/flights', 'POST', {
                flightNumber: document.getElementById('admFlightNo').value.trim(),
                airlineName: document.getElementById('admAirline').value,
                sourceCode: document.getElementById('admSource').value,
                destCode: document.getElementById('admDest').value,
                departureTime: document.getElementById('admDeparture').value,
                durationHours: document.getElementById('admDuration').value,
                economyPrice: document.getElementById('admEcoPrice').value,
                businessPrice: document.getElementById('admBusPrice').value
            }, true);

            document.getElementById('admFlightNo').value = '';
            notify('Đã mở bán chuyến bay mới và tự động khởi tạo 60 ghế!', 'success');
            await loadAdminData();
        } catch (err) {
            notify(err.message, 'error');
        }
    });
}

async function adminCreateAirport(e) {
    if (e) e.preventDefault();
    await withButtonLoading('admCreateAirportBtn', async () => {
        try {
            await api('/admin/airports', 'POST', {
                code: document.getElementById('admAirportCode').value.trim(),
                name: document.getElementById('admAirportName').value.trim(),
                city: document.getElementById('admAirportCity').value.trim()
            }, true);

            document.getElementById('admAirportCode').value = '';
            document.getElementById('admAirportName').value = '';
            document.getElementById('admAirportCity').value = '';
            notify('Đã thêm sân bay mới vào mạng đường bay!', 'success');
            await loadReferenceData();
        } catch (err) {
            notify(err.message, 'error');
        }
    });
}

async function adminDeleteFlight(id, flightNo) {
    const confirmed = await askConfirm({
        title: `Xóa chuyến bay ${flightNo}?`,
        message: 'Chuyến bay sẽ bị gỡ khỏi lịch khai thác nếu chưa có hành khách đặt chỗ.',
        confirmText: 'Xóa chuyến bay',
        danger: true
    });
    if (!confirmed) return;

    try {
        await api(`/admin/flights/${id}`, 'DELETE', null, true);
        notify(`Đã xóa chuyến bay ${flightNo}.`, 'info');
        await loadAdminData();
    } catch (err) {
        notify(err.message, 'error');
    }
}

async function adminApproveRefund(bookingId, pnr) {
    const confirmed = await askConfirm({
        title: `Duyệt hoàn tiền cho PNR ${pnr}?`,
        message: 'Hệ thống sẽ ghi nhận giao dịch hoàn tiền (REFUNDED) cho khách hàng.',
        confirmText: 'Xác nhận hoàn tiền',
        danger: false
    });
    if (!confirmed) return;

    try {
        await api(`/admin/bookings/${bookingId}/refund`, 'POST', null, true);
        notify(`Đã xác nhận hoàn tiền thành công cho PNR ${pnr}!`, 'success');
        await loadAdminData();
    } catch (err) {
        notify(err.message, 'error');
    }
}