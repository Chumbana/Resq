import { useCallback, useEffect, useRef, useState } from 'react';
import {
  api,
  DEMO_MODE,
  getToken,
  setToken,
  setUnauthorizedHandler,
} from './api';
import { Ctx } from './ctx';
import { runLiveUpdates } from './screens/live';
import { MORE_NAV, NAV, TITLE } from './helpers';
import { getSavedCurrentLocation } from './location';
import Auth from './screens/Auth';
import { UserHome, Requests } from './screens/User';
import { NgoHome, NgoTasks, Inventory } from './screens/Ngo';
import { AdminHome, Incidents, Alerts } from './screens/Admin';
import MapScreen from './screens/MapScreen';
import Insights from './screens/Insights';
import WeatherOutlook from './screens/WeatherOutlook';
import Profile from './screens/Profile';
import { notifyMobile, notificationPermission, requestNotificationPermission } from './notifications';
import {
  AdminResources,
  Donations,
  OfficialAlerts,
} from './screens/FeatureScreens';

const SCREENS = {
  user: {
    home: UserHome,
    weather: WeatherOutlook,
    alerts: OfficialAlerts,
    map: MapScreen,
    requests: Requests,
    resources: AdminResources,
    donations: Donations,
    insights: Insights,
    profile: Profile,
  },
  ngo: {
    home: NgoHome,
    weather: WeatherOutlook,
    alerts: OfficialAlerts,
    tasks: NgoTasks,
    map: MapScreen,
    inventory: Inventory,
    donations: Donations,
    insights: Insights,
    profile: Profile,
  },
  admin: {
    home: AdminHome,
    incidents: Incidents,
    alerts: Alerts,
    map: MapScreen,
    resources: AdminResources,
    donations: Donations,
    insights: Insights,
    profile: Profile,
  },
};

const SUBS = { weather: WeatherOutlook };

export default function App() {
  const [user, setUser] = useState(null);
  const [ready, setReady] = useState(!getToken());
  const [tab, setTab] = useState('home');
  const [moreOpen, setMoreOpen] = useState(false);
  const [sub, setSub] = useState(null);
  const [loc, setLoc] = useState(() => getSavedCurrentLocation() || {});
  const [msg, setMsg] = useState('');
  const [notificationState, setNotificationState] = useState('checking');
  const timer = useRef(null);

  const toast = useCallback((message) => {
    setMsg(message);
    clearTimeout(timer.current);
    timer.current = setTimeout(() => setMsg(''), 2600);
  }, []);

  const notify = useCallback((title, body) => {
    toast(body);
    notifyMobile(title, body).catch((error) => {
      console.error('Could not show a mobile notification.', error);
    });
  }, [toast]);

  const enableNotifications = useCallback(async () => {
    try {
      const permission = await requestNotificationPermission();
      setNotificationState(permission);
      toast(permission === 'granted'
        ? 'Notifications enabled'
        : permission === 'unsupported'
          ? 'Notifications are not supported on this device'
          : 'Allow notifications in your device settings to receive alerts');
    } catch (error) {
      setNotificationState('error');
      toast(`Could not enable notifications: ${error.message}`);
    }
  }, [toast]);

  const go = useCallback((nextTab, nextSub = null) => {
    setTab(nextTab);
    setSub(nextSub);
    setMoreOpen(false);
  }, []);

  const logout = useCallback(() => {
    setToken(null);
    setUser(null);
    setTab('home');
    setSub(null);
    setMoreOpen(false);
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(logout);

    if (getToken()) {
      api('/me')
        .then(setUser)
        .catch(logout)
        .finally(() => setReady(true));
    }
  }, [logout]);

  useEffect(() => {
    if (!user || DEMO_MODE) return undefined;

    const controller = new AbortController();
    const onRefresh = (detail) => {
      window.dispatchEvent(
        new CustomEvent('resq:live-update', { detail }),
      );
    };
    const onExpired = () => logout();

    window.addEventListener('resq:session-expired', onExpired);
    runLiveUpdates(onRefresh, controller.signal);

    return () => {
      controller.abort();
      window.removeEventListener('resq:session-expired', onExpired);
    };
  }, [user, logout]);

  useEffect(() => {
    if (!user) {
      setNotificationState('checking');
      return undefined;
    }
    let active = true;
    notificationPermission()
      .then((permission) => active && setNotificationState(permission))
      .catch((error) => {
        console.error('Could not check notification permission.', error);
        if (active) setNotificationState('error');
      });
    return () => { active = false; };
  }, [user?.id]);

  useEffect(() => {
    if (!user || DEMO_MODE) return undefined;
    let active = true;
    let tasksReady = false;
    let taskRequestPending = false;
    let alertRequestPending = false;
    let alertsReady = false;
    let alertIds = new Set();
    let taskStatuses = new Map();

    async function checkTasks() {
      if (user.role !== 'ngo' || taskRequestPending) return;
      taskRequestPending = true;
      try {
        const tasks = await api('/tasks');
        if (!active) return;
        const nextStatuses = new Map(tasks.map((task) => [String(task.id), task.status]));
        if (tasksReady) {
          for (const task of tasks) {
            const id = String(task.id);
            if (task.status === 'assigned' && taskStatuses.get(id) !== 'assigned') {
              const incident = task.incident || {};
              notify('New relief task assigned', incident.title || `Task for ${incident.area || 'an incident'}`);
            }
          }
        }
        taskStatuses = nextStatuses;
        tasksReady = true;
      } catch (error) {
        console.warn('Could not check for newly assigned NGO tasks.', error);
      } finally {
        taskRequestPending = false;
      }
    }

    async function checkAlerts() {
      if (alertRequestPending) return;
      alertRequestPending = true;
      try {
        const result = await api('/advanced/alerts');
        if (!active) return;
        const alerts = result?.official_sachet_alerts || [];
        const nextIds = new Set(alerts.map((alert) => String(alert.id)).filter(Boolean));
        if (alertsReady) {
          const fresh = alerts.filter((alert) => !alertIds.has(String(alert.id)));
          fresh.slice(0, 3).forEach((alert) => {
            notify(
              alert.event || 'New official alert',
              alert.headline || alert.instruction || 'An official alert is available for your subscribed region.',
            );
          });
        }
        alertIds = nextIds;
        alertsReady = true;
      } catch (error) {
        console.warn('Could not check for new official alerts.', error);
      } finally {
        alertRequestPending = false;
      }
    }

    const onLiveUpdate = (event) => {
      const topic = event.detail?.topic;
      if (topic === 'tasks') checkTasks();
      if (topic === 'alerts') checkAlerts();
    };
    window.addEventListener('resq:live-update', onLiveUpdate);
    checkTasks();
    checkAlerts();
    const taskTimer = user.role === 'ngo' ? setInterval(checkTasks, 20000) : null;
    const alertTimer = setInterval(checkAlerts, 60000);

    return () => {
      active = false;
      window.removeEventListener('resq:live-update', onLiveUpdate);
      if (taskTimer) clearInterval(taskTimer);
      clearInterval(alertTimer);
    };
  }, [user?.id, user?.role, notify]);

  function normalizeUser(sessionUser) {
    const role = String(sessionUser?.role || 'user').toLowerCase();

    return {
      ...sessionUser,
      role: role.includes('admin')
        ? 'admin'
        : role.includes('ngo')
          ? 'ngo'
          : 'user',
    };
  }

  function onSession(session) {
    setToken(session.token);
    setUser(normalizeUser(session.user));
    go('home');
  }

  const ctx = {
    user,
    setUser,
    tab,
    go,
    toast,
    notify,
    loc,
    setLoc,
    logout,
  };

  let content;

  if (!ready) {
    content = (
      <main>
        <div className="card mute">Loading…</div>
      </main>
    );
  } else if (!user) {
    content = <Auth onSession={onSession} />;
  } else {
    const roleScreens = SCREENS[user.role] || SCREENS.user;
    const Screen = SUBS[sub] || roleScreens[tab] || roleScreens.home;

    const title = sub === 'weather'
      ? 'Weather & Alerts'
      : ({
          home: TITLE[user.role],
          weather: 'Weather & Alerts',
          alerts: 'Official Alerts',
          map: 'Live Map & Safe Places',
          requests: 'My Reports',
          tasks: 'NGO Tasks',
          inventory: 'Inventory & Vehicles',
          donations: 'Donations',
          incidents: 'Incident Management',
          resources: 'NGO & Resource Directory',
          insights: 'Disaster News & Risk',
          profile: 'Profile & Settings',
        }[tab] || TITLE[user.role]);
    const primaryItems = NAV[user.role] || NAV.user;
    const moreItems = MORE_NAV[user.role] || MORE_NAV.user;
    const secondaryActive = moreItems.some(([id]) => id === tab);

    content = (
      <>
        <div className="hd">
          <svg width="26" height="26" viewBox="0 0 24 24" aria-hidden="true">
            <path
              d="M12 2l8 3v6c0 5-3.5 9-8 11-4.5-2-8-6-8-11V5z"
              fill="#17a08c"
            />
            <path
              d="M8 12l3 3 5-6"
              stroke="#fff"
              strokeWidth="2"
              fill="none"
            />
          </svg>

          <b>{title}</b>

          <button
            type="button"
            className="notification-toggle"
            onClick={enableNotifications}
            disabled={notificationState === 'granted' || notificationState === 'unsupported'}
            aria-label={notificationState === 'granted' ? 'Notifications enabled' : 'Enable notifications'}
            title={notificationState === 'granted' ? 'Notifications enabled' : 'Enable notifications and vibration'}
          >
            {notificationState === 'granted' ? '🔔 On' : '🔔 Enable'}
          </button>

          {DEMO_MODE && (
            <span className="preview-badge">PREVIEW · local only</span>
          )}
        </div>

        <main className={tab === 'insights' && !sub ? 'dk' : ''}>
          <Screen key={`${tab}-${sub}`} />
        </main>

        {moreOpen && (
          <div className="more-menu" role="menu" aria-label="More destinations">
            {moreItems.map(([id, icon, label]) => (
              <button
                type="button"
                key={id}
                role="menuitem"
                className={tab === id && !sub ? 'on' : ''}
                onClick={() => go(id)}
              >
                <span>{icon}</span>
                {label}
              </button>
            ))}
          </div>
        )}

        <nav>
          {primaryItems.map(([id, icon, label]) => (
            <button
              type="button"
              key={id}
              className={tab === id && !sub ? 'on' : ''}
              onClick={() => go(id)}
            >
              <span>{icon}</span>
              {label}
            </button>
          ))}
          <button
            type="button"
            className={moreOpen || secondaryActive ? 'on' : ''}
            aria-expanded={moreOpen}
            aria-label="More destinations"
            onClick={() => setMoreOpen((open) => !open)}
          >
            <span>•••</span>
            More
          </button>
        </nav>
      </>
    );
  }

  return (
    <Ctx.Provider value={ctx}>
      <div id="app">{content}</div>
      <div id="toast" className={msg ? 'on' : ''}>{msg}</div>
    </Ctx.Provider>
  );
}