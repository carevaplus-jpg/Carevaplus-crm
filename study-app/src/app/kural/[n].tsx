import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { Share, StyleSheet, View } from 'react-native';
import Animated, { FadeInLeft, FadeInRight } from 'react-native-reanimated';

import { getKural, KURAL_COUNT, shareText } from '@/data/wisdom';
import { useStore } from '@/store';
import { colors, radius, space } from '@/theme/tokens';
import { Header, Icon, IconButton, KuralCard, Screen, Tap, T } from '@/ui';

export default function KuralDetail() {
  const params = useLocalSearchParams<{ n: string }>();
  const [n, setN] = useState(() => Math.min(KURAL_COUNT, Math.max(1, Number(params.n) || 1)));
  const [dir, setDir] = useState<1 | -1>(1);
  const kural = getKural(n);
  const fav = useStore((s) => s.data.favourites[`k${n}`]);
  const toggleFavourite = useStore((s) => s.toggleFavourite);
  const saved = !!fav && !fav.deleted;
  const go = (d: 1 | -1) => {
    setDir(d);
    setN((x) => ((x - 1 + d + KURAL_COUNT) % KURAL_COUNT) + 1);
  };
  return (
    <Screen
      header={
        <Header
          title={`திருக்குறள் ${n}`}
          subtitle={`${kural.paal.ta} · ${kural.paal.en} · அதிகாரம் ${kural.chapter}`}
          right={<IconButton icon={saved ? 'bookmark' : 'bookmark-outline'} color={saved ? colors.amber : colors.text} label={saved ? 'Remove from favourites' : 'Save to favourites'} onPress={() => toggleFavourite(n)} />}
        />
      }
      palette={['#B8862F', '#7B4CFF', '#1A9E86']}>
      <Animated.View key={n} entering={(dir === 1 ? FadeInRight : FadeInLeft).springify().damping(17)}>
        <KuralCard kural={kural} />
      </Animated.View>
      <View style={styles.nav}>
        <Tap onPress={() => go(-1)} style={styles.btn} accessibilityLabel="Previous kural">
          <Icon name="chevron-back" size={20} color={colors.text} />
          <T variant="bodyStrong">{n === 1 ? KURAL_COUNT : n - 1}</T>
        </Tap>
        <Tap onPress={() => Share.share({ message: shareText(kural) }).catch(() => {})} style={styles.btn} accessibilityLabel="Share this kural">
          <Icon name="share-social-outline" size={20} color={colors.text} />
          <T variant="bodyStrong">Share</T>
        </Tap>
        <Tap onPress={() => go(1)} style={styles.btn} accessibilityLabel="Next kural">
          <T variant="bodyStrong">{n === KURAL_COUNT ? 1 : n + 1}</T>
          <Icon name="chevron-forward" size={20} color={colors.text} />
        </Tap>
      </View>
    </Screen>
  );
}

const styles = StyleSheet.create({
  nav: { flexDirection: 'row', gap: space.sm },
  btn: { flex: 1, flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: 6, paddingVertical: space.md, borderRadius: radius.md, backgroundColor: colors.surface, borderWidth: 1, borderColor: colors.border },
});
