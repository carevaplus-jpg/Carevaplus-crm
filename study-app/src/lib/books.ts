import * as WebBrowser from 'expo-web-browser';
import { Linking } from 'react-native';

import { bookUrl, type NcertBook } from '@/data/books';
import { colors } from '@/theme/tokens';

/** Opens an NCERT book on ncert.nic.in in the in-app browser (falls back to the system browser). */
export async function openBook(b: NcertBook) {
  const url = bookUrl(b);
  try {
    await WebBrowser.openBrowserAsync(url, { toolbarColor: colors.bg, controlsColor: colors.primary, enableBarCollapsing: true });
  } catch {
    Linking.openURL(url).catch(() => {});
  }
}
