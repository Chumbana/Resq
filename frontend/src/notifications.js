import { Capacitor } from '@capacitor/core';
import { Haptics } from '@capacitor/haptics';
import { LocalNotifications } from '@capacitor/local-notifications';

let nextNotificationId = 1;

export async function notificationPermission() {
  if (Capacitor.isNativePlatform()) {
    const result = await LocalNotifications.checkPermissions();
    return result.display;
  }
  return typeof Notification === 'undefined' ? 'unsupported' : Notification.permission;
}

export async function requestNotificationPermission() {
  if (Capacitor.isNativePlatform()) {
    const current = await LocalNotifications.checkPermissions();
    if (current.display === 'granted') return current.display;
    const requested = await LocalNotifications.requestPermissions();
    return requested.display;
  }
  if (typeof Notification === 'undefined') return 'unsupported';
  return Notification.requestPermission();
}

async function vibrate() {
  try {
    if (Capacitor.isNativePlatform()) {
      await Haptics.vibrate({ duration: 450 });
      return;
    }
  } catch (error) {
    console.warn('Native vibration was unavailable; trying browser vibration.', error);
  }
  if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
    navigator.vibrate([180, 90, 180]);
  }
}

export async function notifyMobile(title, body) {
  await vibrate();
  if (await notificationPermission() !== 'granted') return false;

  if (Capacitor.isNativePlatform()) {
    await LocalNotifications.schedule({
      notifications: [{
        id: nextNotificationId++,
        title,
        body,
        schedule: { at: new Date(Date.now() + 250) },
      }],
    });
    return true;
  }

  new Notification(title, { body });
  return true;
}
