        const FIREBASE_URL = "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app";
        const apiKey = (typeof CONFIG !== 'undefined' && CONFIG.FIREBASE_API_KEY) ? CONFIG.FIREBASE_API_KEY : 'AIzaSyAapqxMCk3CYkccwhPCL_5h4pWjxtKozJg';
        firebase.initializeApp({
            databaseURL: FIREBASE_URL,
            apiKey: apiKey,
            projectId: 'laptimer-pit',
            authDomain: 'laptimer-pit.firebaseapp.com',
            storageBucket: 'laptimer-pit.firebasestorage.app'
        });
        const db = firebase.database();
        window.db = db;
        const auth = firebase.auth();
        window.pitFirebaseDb = db;
        let circuitsListenerAttached = false;
        auth.onAuthStateChanged(async user => {
            if (!user) {
                try { await auth.signInAnonymously(); } catch (err) { console.error('Firebase Anonymous Auth failed:', err); }
                return;
            }
            window.currentUserUid = user.uid;
            window.currentUserEmail = user.email || null;
            try {
                const adminSnapshot = await db.ref('admins/' + user.uid).once('value');
                window.isPitAdmin = adminSnapshot.val() === true;
            } catch (err) {
                window.isPitAdmin = false;
                console.warn('Could not read pit admin status:', err);
            }
            loadCircuitsRepository();
            updateAuthStatus(user);
        });

        function updateAuthStatus(user) {
            const label = document.getElementById('auth-user-label');
            const adminBadge = document.getElementById('auth-admin-badge');
            const signIn = document.getElementById('auth-open-button');
            const signOut = document.getElementById('auth-sign-out-button');
            if (label) label.textContent = user && !user.isAnonymous && user.email ? user.email : 'Guest (Anonymous)';
            if (adminBadge) adminBadge.classList.toggle('hidden', window.isPitAdmin !== true);
            if (signIn) signIn.classList.toggle('hidden', Boolean(user && !user.isAnonymous));
            if (signOut) signOut.classList.toggle('hidden', !(user && !user.isAnonymous));
        }

        function showAuthError(error) {
            const message = document.getElementById('auth-error-message');
            if (message) { message.textContent = error?.message || 'Authentication failed.'; message.classList.remove('hidden'); }
        }

        document.getElementById('auth-open-button')?.addEventListener('click', () => document.getElementById('auth-panel')?.classList.remove('hidden'));
        document.getElementById('auth-close-button')?.addEventListener('click', () => document.getElementById('auth-panel')?.classList.add('hidden'));
        document.getElementById('email-auth-form')?.addEventListener('submit', event => event.preventDefault());
        async function setEmailAuthPersistence() {
            const rememberChecked = document.getElementById('auth-remember')?.checked ?? true;
            const persistence = rememberChecked
                ? firebase.auth.Auth.Persistence.LOCAL
                : firebase.auth.Auth.Persistence.SESSION;
            await auth.setPersistence(persistence);
        }
        document.getElementById('auth-sign-in-button')?.addEventListener('click', async () => {
            try {
                await setEmailAuthPersistence();
                await auth.signInWithEmailAndPassword(document.getElementById('auth-email').value.trim(), document.getElementById('auth-password').value);
                document.getElementById('auth-panel').classList.add('hidden');
            } catch (error) { showAuthError(error); }
        });
        document.getElementById('auth-create-button')?.addEventListener('click', async () => {
            try {
                await setEmailAuthPersistence();
                await auth.createUserWithEmailAndPassword(document.getElementById('auth-email').value.trim(), document.getElementById('auth-password').value);
                document.getElementById('auth-panel').classList.add('hidden');
            } catch (error) { showAuthError(error); }
        });
        document.getElementById('auth-reset-button')?.addEventListener('click', async () => {
            const email = document.getElementById('auth-email').value.trim();
            if (!email) { showAuthError(new Error('Enter your email address first.')); return; }
            try { await auth.sendPasswordResetEmail(email); showAuthError(new Error('Password reset email sent.')); }
            catch (error) { showAuthError(error); }
        });
        document.getElementById('auth-sign-out-button')?.addEventListener('click', async () => {
            try { await auth.signOut(); }
            catch (error) { showAuthError(error); }
        });
        let activeTeamName = null;
        Object.defineProperty(window, 'teamName', { configurable: true, get: () => activeTeamName, set: value => { activeTeamName = value; } });
        Object.defineProperty(window, 'activeTeamName', { configurable: true, get: () => activeTeamName, set: value => { activeTeamName = value; } });

        db.ref('.info/connected').on('value', snap => {
            const connected = snap.val() === true;
            const dot = document.getElementById('connection-dot');
            const statusTxt = document.getElementById('connection-status-text');
            if (dot && statusTxt) {
                if (connected) {
                    dot.className = 'w-2.5 h-2.5 rounded-full bg-emerald-500 animate-pulse';
                    statusTxt.innerText = 'Online';
                    statusTxt.className = 'text-xs text-emerald-400 font-semibold';
                    if (activeTeamName) {
                        initPitListeners(activeTeamName);
                        loadCircuitsRepository();
                    }
                } else {
                    dot.className = 'w-2.5 h-2.5 rounded-full bg-red-500';
                    statusTxt.innerText = 'Offline';
                    statusTxt.className = 'text-xs text-red-400 font-semibold';
                }
            }
        });

        function showLoginError(msg) {
            const errDiv = document.getElementById('login-error-msg');
            if (errDiv) {
                errDiv.innerText = msg || 'Error: Team not found or incorrect PIN.';
                errDiv.classList.remove('hidden');
            }
        }

        function hideLoginError() {
            const errDiv = document.getElementById('login-error-msg');
            if (errDiv) {
                errDiv.classList.add('hidden');
            }
        }

        async function sha256(salt, pin) {
            const encoder = new TextEncoder();
            const data = encoder.encode(salt + pin.trim());
            const hashBuffer = await crypto.subtle.digest('SHA-256', data);
            const hashArray = Array.from(new Uint8Array(hashBuffer));
            return hashArray.map(b => b.toString(16).padStart(2, '0')).join('');
        }

        function randomSalt() {
            // Cryptographically strong 16-byte salt rendered as hex (never Math.random)
            const bytes = new Uint8Array(16);
            crypto.getRandomValues(bytes);
            return Array.from(bytes, b => b.toString(16).padStart(2, '0')).join('');
        }

        window.currentLoginMode = 'existing';

        window.setLoginMode = function(mode) {
            window.currentLoginMode = mode;
            const btnExisting = document.getElementById('tab-login-existing');
            const btnCreate = document.getElementById('tab-login-create');
            if (mode === 'existing') {
                btnExisting.className = "flex-1 py-2 text-xs font-bold uppercase tracking-wider border-b-2 border-red-500 text-white";
                btnCreate.className = "flex-1 py-2 text-xs font-bold uppercase tracking-wider text-slate-400 border-b-2 border-transparent hover:text-slate-200";
            } else {
                btnCreate.className = "flex-1 py-2 text-xs font-bold uppercase tracking-wider border-b-2 border-red-500 text-white";
                btnExisting.className = "flex-1 py-2 text-xs font-bold uppercase tracking-wider text-slate-400 border-b-2 border-transparent hover:text-slate-200";
            }
        };

        function teamExistsError() {
            const error = new Error('Team name already exists. Please choose a different team name or connect to existing.');
            error.code = 'TEAM_EXISTS';
            return error;
        }

        async function verifyTeamCredentials(teamName, pin) {
            try {
                let meta = null;
                try {
                    const metaSnap = await db.ref('rooms/' + teamName + '/meta').once('value');
                    meta = metaSnap.val();
                } catch (e) {
                    console.warn('Could not read room meta:', e);
                    return false; // Fail closed: a read/permission error must never open the dashboard
                }

                if (meta) {
                    if (window.currentLoginMode === 'create') {
                        throw teamExistsError();
                    }
                    if (!meta.pinHash || !meta.salt) {
                        return false; // Legacy plaintext PINs are never accepted
                    }
                    const computed = await sha256(meta.salt, pin);
                    return computed.toLowerCase() === String(meta.pinHash).toLowerCase();
                }

                try {
                    const teamSnap = await db.ref('teams/' + teamName).once('value');
                    const teamData = teamSnap.val();
                    if (teamData) {
                        if (window.currentLoginMode === 'create') {
                            throw teamExistsError();
                        }
                        if (!teamData.pinHash || !teamData.salt) {
                            return false; // Legacy plaintext PINs are never accepted
                        }
                        const computed = await sha256(teamData.salt, pin);
                        return computed.toLowerCase() === String(teamData.pinHash).toLowerCase();
                    }
                } catch (e) {
                    if (e && e.code === 'TEAM_EXISTS') throw e;
                    console.warn('Could not read team data:', e);
                    return false; // Fail closed on read/permission errors
                }

                if (window.currentLoginMode === 'existing') {
                    return false; // Team not found for existing login
                }

                // If mode === 'create' and room does not exist, create new team and room
                const salt = randomSalt();
                const pinHash = await sha256(salt, pin.trim());
                const now = Date.now();
                const newMeta = {
                    code: teamName,
                    name: teamName,
                    circuitId: 'Circuit 1',
                    createdBy: auth.currentUser ? auth.currentUser.uid : 'web_crew_chief',
                    createdAt: now,
                    pinHash: pinHash,
                    salt: salt,
                    leaderUid: auth.currentUser ? auth.currentUser.uid : 'web_crew_chief',
                    mode: 'endurance',
                    updatedAt: now
                };

                await db.ref('rooms/' + teamName + '/meta').set(newMeta);
                await db.ref('teams/' + teamName).set({
                    name: teamName,
                    pinHash: pinHash,
                    salt: salt,
                    updatedAt: now
                });
                await db.ref('rooms/' + teamName + '/session').set({
                    state: 'LOBBY',
                    currentPilotId: '',
                    startedAt: 0,
                    finishedAt: 0
                });

                return true;
            } catch (err) {
                // Team-exists is the only error surfaced to the user; everything else fails closed
                if (err && err.code === 'TEAM_EXISTS') throw err;
                console.error('Credential verification & creation error:', err);
                return false; // Never bypass PIN validation on network, permission or read errors
            }
        }

        const PIT_SESSION_KEY = 'laptimer_pit_session';
        const PIT_SESSION_FLAG_KEY = 'laptimer_pit_session_active';

        function savePitSession(teamName) {
            try {
                // Never persist the PIN: only the team code and a timestamp are stored
                const sessionData = {
                    teamName: teamName,
                    loginTs: Date.now()
                };
                localStorage.setItem(PIT_SESSION_KEY, JSON.stringify(sessionData));
                // Tab-scoped proof that the PIN was verified during this browser session
                sessionStorage.setItem(PIT_SESSION_FLAG_KEY, teamName);
            } catch (e) {}
        }

        function clearPitSession() {
            try {
                localStorage.removeItem(PIT_SESSION_KEY);
                sessionStorage.removeItem(PIT_SESSION_FLAG_KEY);
            } catch (e) {}
            activeTeamName = null;
        }

        function checkSavedPitSession() {
            try {
                const saved = localStorage.getItem(PIT_SESSION_KEY);
                if (!saved) return;
                let session = null;
                try { session = JSON.parse(saved); } catch (_) { session = null; }
                if (!session || typeof session !== 'object' || session.pin !== undefined) {
                    clearPitSession(); // Discard legacy sessions that stored a plaintext PIN
                    return;
                }
                const activeFlag = sessionStorage.getItem(PIT_SESSION_FLAG_KEY);
                const now = Date.now();
                const twentyFourHours = 86400000;
                // A verified, tab-scoped session flag is required; otherwise re-authentication is mandatory
                if (session.teamName && activeFlag === session.teamName && session.loginTs && (now - session.loginTs < twentyFourHours)) {
                    activeTeamName = session.teamName;
                    session.loginTs = now;
                    localStorage.setItem(PIT_SESSION_KEY, JSON.stringify(session));

                    document.getElementById('login-section').classList.add('hidden');
                    document.getElementById('dashboard-section').classList.remove('hidden');
                    document.getElementById('team-info-badge').classList.remove('hidden');
                    document.getElementById('team-info-badge').classList.add('flex');
                    document.getElementById('lbl-team-name').innerText = session.teamName;
                    const liveRoomLbl = document.getElementById('lbl-live-room');
                    if (liveRoomLbl) liveRoomLbl.innerText = session.teamName;
                    initPitListeners(session.teamName);
                    loadCircuitsRepository();
                } else {
                    clearPitSession();
                }
            } catch (err) {
                clearPitSession();
            }
        }

        window.logoutPit = function() {
            if (!confirm('Are you sure you want to log out of the Pit Wall Dashboard?')) return;
            clearPitSession();
            window.location.reload();
        };

        window.pitCache = {
            requests: null,
            pilots: null,
            drivers: null,
            devices: null,
            currentPilotId: null,
            live: null
        };

        let renderTimeout = null;
        function scheduleRender(teamName) {
            if (renderTimeout) return;
            renderTimeout = setTimeout(() => {
                renderTimeout = null;
                renderPendingRequests(teamName, window.pitCache.requests);
                renderAcceptedPilots(teamName, window.pitCache.requests);
            }, 50);
        }

        function initPitListeners(teamName) {
            db.ref(`rooms/${teamName}/requests`).on('value', snapshot => {
                window.pitCache.requests = snapshot.val();
                scheduleRender(teamName);
            }, err => { console.warn('Error reading requests:', err); });

            db.ref(`rooms/${teamName}/pending`).on('value', snapshot => {
                if (snapshot.val() && typeof snapshot.val() === 'object') {
                    window.pitCache.requests = Object.assign({}, snapshot.val(), window.pitCache.requests);
                    scheduleRender(teamName);
                }
            }, err => { console.warn('Error reading pending:', err); });

            db.ref(`rooms/${teamName}/pilots`).on('value', snapshot => {
                window.pitCache.pilots = snapshot.val();
                window.teamPilotsData = snapshot.val();
                scheduleRender(teamName);
            }, err => { console.warn('Error reading pilots:', err); });

            db.ref(`rooms/${teamName}/drivers`).on('value', snapshot => {
                window.pitCache.drivers = snapshot.val();
                window.teamDriversData = snapshot.val();
                scheduleRender(teamName);
            }, err => { console.warn('Error reading drivers:', err); });

            db.ref(`rooms/${teamName}/devices`).on('value', snapshot => {
                window.pitCache.devices = snapshot.val();
                window.teamDevicesData = snapshot.val();
                purgeStaleDevices(teamName, window.teamDevicesData);
                scheduleRender(teamName);
            }, err => { console.warn('Error reading devices:', err); });

            db.ref(`rooms/${teamName}/session/currentPilotId`).on('value', snapshot => {
                window.pitCache.currentPilotId = snapshot.val();
                window.currentActiveDriverId = snapshot.val();
                scheduleRender(teamName);
            }, err => { console.warn('Error reading currentPilotId:', err); });

            db.ref(`rooms/${teamName}/live`).on('value', snapshot => {
                window.pitCache.live = snapshot.val();
                renderLiveTiming(snapshot.val());
            }, err => {
                console.warn('Error reading live telemetry:', err);
            });
        }

        function purgeStaleDevices(teamName, devices) {
            if (!devices || typeof devices !== 'object') return;
            const now = Date.now();
            const twentyFourHours = 86400000;
            Object.keys(devices).forEach(devId => {
                const dev = devices[devId];
                if (dev && typeof dev === 'object') {
                    const status = (dev.status || '').toLowerCase();
                    const lastSeen = dev.lastSeenTs || 0;
                    if (status === 'offline' && lastSeen > 0 && (now - lastSeen > twentyFourHours)) {
                        db.ref(`rooms/${teamName}/devices/${devId}`).remove();
                        db.ref(`rooms/${teamName}/pilots/${devId}`).remove();
                    }
                }
            });
        }

        window.updatePilotStatus = function(teamName, requestKey, status, pilotId, pilotName) {
            try {
                const updateObj = { status: status };
                db.ref(`rooms/${teamName}/requests/${requestKey}`).update(updateObj);
                db.ref(`rooms/${teamName}/pending/${requestKey}`).update(updateObj);

                const pid = pilotId || requestKey;
                const pName = pilotName || pid;

                if (status === 'ACCEPTED') {
                    db.ref(`rooms/${teamName}/pilots/${pid}/info`).update({
                        id: pid,
                        name: pName,
                        status: 'READY',
                        lastSeenTs: Date.now()
                    });
                    db.ref(`rooms/${teamName}/members/${requestKey}`).update({
                        role: 'pilot',
                        name: pName,
                        t: Date.now()
                    });
                }
            } catch (err) {
                console.error('Error updating pilot status:', err);
            }
        };

        window.removePilotFromTeam = function(teamName, driverId, driverName) {
            if (!confirm(`WARNING: Are you sure you want to remove ${driverName || driverId} from the team? They will lose access immediately.`)) return;
            try {
                db.ref(`rooms/${teamName}/requests/${driverId}`).remove();
                db.ref(`rooms/${teamName}/pending/${driverId}`).remove();
                db.ref(`rooms/${teamName}/members/${driverId}`).remove();
                db.ref(`rooms/${teamName}/pilots/${driverId}`).remove();
            } catch (err) {
                console.error('Error removing pilot:', err);
            }
        };

        function loadCircuitsRepository() {
            const circuitsRef = db.ref('circuits');
            if (circuitsListenerAttached) circuitsRef.off('value');
            circuitsListenerAttached = true;
            circuitsRef.on('value', snapshot => {
                window.circuitRepositoryData = snapshot.val() || {};
                const container = document.getElementById('circuits-repository-list');
                if (!container) return;
                container.innerHTML = '';
                try {
                    const circuits = snapshot.val();
                    if (!circuits || typeof circuits !== 'object') {
                        container.innerHTML = '<p class="text-slate-500 text-sm italic">No synchronized circuits found.</p>';
                        return;
                    }
                    let count = 0;
                    Object.keys(circuits).forEach(circuitId => {
                        const circuit = circuits[circuitId];
                        if (circuit && typeof circuit === 'object') {
                            count++;
                            const row = document.createElement('article');
                            row.className = 'rounded-xl border border-slate-700 bg-slate-900/60 p-4';
                            const header = document.createElement('div');
                            header.className = 'flex items-center justify-between gap-2';
                            const title = document.createElement('h4');
                            title.className = 'font-bold text-white';
                            title.textContent = circuit.name || circuitId;
                            const badgeSlot = document.createElement('div');
                            badgeSlot.className = 'flex items-center gap-1';
                            const isOfficial = circuit.official === true;
                            const canEdit = Boolean(window.isPitAdmin || (!isOfficial && circuit.ownerUid && circuit.ownerUid === window.currentUserUid));
                            const badge = document.createElement('span');
                            badge.className = `inline-flex rounded-full px-2 py-0.5 text-[10px] font-bold ${isOfficial ? 'bg-emerald-500/20 text-emerald-300' : 'bg-cyan-500/20 text-cyan-300'}`;
                            badge.textContent = isOfficial ? 'OFFICIAL' : circuit.ownerUid === window.currentUserUid ? 'MINE' : '-';
                            badgeSlot.appendChild(badge);
                            if (circuit.hasRealDemo === true) {
                                const demoBadge = document.createElement('span');
                                demoBadge.className = 'inline-flex rounded-full bg-cyan-500/20 px-2 py-0.5 text-[10px] font-bold text-cyan-300';
                                demoBadge.textContent = 'REAL DEMO';
                                demoBadge.title = 'Real telemetry demo available';
                                badgeSlot.appendChild(demoBadge);
                            }
                            header.append(title, badgeSlot);
                            const preview = document.createElement('canvas');
                            preview.className = 'circuit-card-canvas w-full h-36 bg-slate-900 rounded-lg border border-slate-700/80 block my-3';
                            preview.setAttribute('aria-label', `${circuit.name || circuitId} circuit layout preview`);
                            preview.dataset.circuitId = circuitId;
                            const footer = document.createElement('div');
                            footer.className = 'flex items-center justify-between gap-2';
                            const sectors = document.createElement('span');
                            sectors.className = 'text-xs font-mono text-slate-300';
                            sectors.textContent = `Sectors: ${circuit.sectorCount || 0}`;
                            const actions = document.createElement('div');
                            actions.className = 'flex justify-end gap-1.5';
                            const clone = document.createElement('button');
                            clone.className = 'bg-cyan-800 hover:bg-cyan-700 px-2 py-1 rounded text-[10px] font-bold';
                            clone.textContent = 'CLONE';
                            clone.onclick = () => window.cloneCircuit(circuitId);
                            actions.append(clone);
                            if (canEdit) {
                                const edit = document.createElement('button');
                                edit.className = 'bg-sky-700 hover:bg-sky-600 px-2 py-1 rounded text-[10px] font-bold';
                                edit.textContent = 'EDIT';
                                edit.onclick = () => window.CircuitEditor.openEdit(circuitId, circuit);
                                const remove = document.createElement('button');
                                remove.className = 'bg-red-900/70 hover:bg-red-700 px-2 py-1 rounded text-[10px] font-bold text-red-200';
                                remove.textContent = 'DELETE';
                                remove.onclick = () => window.CircuitEditor.deleteCircuit(circuitId);
                                actions.append(edit, remove);
                            }
                            footer.append(sectors, actions);
                            row.append(header, preview, footer);
                            container.appendChild(row);
                        }
                    });
                    if (count === 0) {
                        container.innerHTML = '<p class="text-slate-500 text-sm italic">No synchronized circuits found.</p>';
                    }
                    container.querySelectorAll('.circuit-card-canvas').forEach(canvas => {
                        const circuitId = canvas.dataset.circuitId;
                        if (circuits[circuitId]) renderCircuitCardPreview(canvas, circuits[circuitId]);
                    });
                } catch (err) {
                    console.error('Error loading circuits repository:', err);
                    container.innerHTML = '<p class="text-slate-500 text-sm italic">No synchronized circuits found.</p>';
                }
            }, err => {
                console.warn('Error reading circuits node:', err);
                const container = document.getElementById('circuits-repository-list');
                if (container) container.innerHTML = '<p class="text-slate-500 text-sm italic">No synchronized circuits found.</p>';
            });
        }

        function bindSectionToggle(buttonId, contentId, storageKey) {
            const button = document.getElementById(buttonId), content = document.getElementById(contentId);
            if (!button || !content || button.dataset.bound) return;
            const apply = hidden => {
                content.classList.toggle('hidden', hidden);
                button.textContent = hidden ? 'Show' : 'Hide';
            };
            let hidden = false;
            try { hidden = localStorage.getItem(storageKey) === 'true'; } catch (_) {}
            apply(hidden);
            button.dataset.bound = 'true';
            button.onclick = () => {
                hidden = !hidden;
                apply(hidden);
                try { localStorage.setItem(storageKey, String(hidden)); } catch (_) {}
            };
        }
        bindSectionToggle('liveTimingToggle', 'liveTimingContent', 'pitPanelLiveTimingHidden');
        bindSectionToggle('circuitsRepositoryToggle', 'circuitsRepositoryContent', 'pitPanelCircuitsRepositoryHidden');
        window.addEventListener('resize', () => {
            document.querySelectorAll('.circuit-card-canvas').forEach(canvas => {
                const id = canvas.dataset.circuitId;
                if (id && window.circuitRepositoryData?.[id]) renderCircuitCardPreview(canvas, window.circuitRepositoryData[id]);
            });
        });

        window.cloneCircuit = async function(sourceKey) {
            try {
                const snapshot = await db.ref('circuits/' + sourceKey).once('value');
                const source = snapshot.val();
                if (!source) throw new Error('Circuit not found.');
                window.CircuitEditor.openClone(sourceKey, source);
            } catch (error) {
                console.error('Could not clone circuit:', error);
                alert('Could not clone circuit: ' + error.message);
            }
        };

        document.getElementById('login-form').addEventListener('submit', async (e) => {
            e.preventDefault();
            hideLoginError();
            const teamName = document.getElementById('team-name-input').value.trim().toUpperCase();
            const pin = document.getElementById('team-pin-input').value.trim();
            const remember = document.getElementById('remember-session-checkbox')?.checked ?? true;

            try {
                const isValid = await verifyTeamCredentials(teamName, pin);
                if (isValid) {
                    activeTeamName = teamName;
                    if (remember) {
                        savePitSession(teamName);
                    }
                    document.getElementById('login-section').classList.add('hidden');
                    document.getElementById('dashboard-section').classList.remove('hidden');
                    document.getElementById('team-info-badge').classList.remove('hidden');
                    document.getElementById('team-info-badge').classList.add('flex');
                    document.getElementById('lbl-team-name').innerText = teamName;
                    const liveRoomLbl = document.getElementById('lbl-live-room');
                    if (liveRoomLbl) liveRoomLbl.innerText = teamName;
                    initPitListeners(teamName);
                    loadCircuitsRepository();
                } else {
                    showLoginError('Error: Team not found or incorrect PIN.');
                }
            } catch (err) {
                console.error(err);
                if (err && err.code === 'TEAM_EXISTS') {
                    showLoginError(err.message);
                } else {
                    showLoginError('Network error connecting to Firebase. Check your connection.');
                }
            }
        });

        document.addEventListener('DOMContentLoaded', () => {
            checkSavedPitSession();
        });





        window.showLoginError = showLoginError;
        window.hideLoginError = hideLoginError;
        window.sha256 = sha256;
        window.verifyTeamCredentials = verifyTeamCredentials;
        window.savePitSession = savePitSession;
        window.checkExistingPitSession = checkSavedPitSession;
        window.clearPitSession = clearPitSession;
        window.initPitListeners = initPitListeners;
        window.loadCircuitsRepository = loadCircuitsRepository;
        window.checkSavedPitSession = checkSavedPitSession;
