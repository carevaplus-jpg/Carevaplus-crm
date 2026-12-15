import { router } from 'expo-router';
import { useEffect, useMemo, useState } from 'react';
import { Share, StyleSheet, View } from 'react-native';
import Animated, { FadeInDown, FlipInYLeft } from 'react-native-reanimated';

import { getKural, kuralOfDay, randomKural, sayingOfDay, searchKurals, shareText, STUDY_CHAPTERS, type Kural } from '@/data/wisdom';
import { dayKey } from '@/lib/dates';
import { useStore } from '@/store';
import { live } from '@/store/selectors';
import { colors, fonts, radius, space } from '@/theme/tokens';
import { Button, Chip, Confetti, Field, Glass, Header, Icon, KuralCard, SayingCard, Screen, Section, Tap, T } from '@/ui';

export default function Wisdom() {
  const today = useMemo(() => kuralOfDay(), []);
  const saying = useMemo(() => sayingOfDay(), []);
  const [kural, setKural] = useState<Kural>(today);
  const [query, setQuery] = useState('');
  const [chapter, setChapter] = useState<number | null>(null);
  // confetti the first time today's kural is opened
  const [burst] = useState(() => (useStore.getState().data.wisdom[dayKey()] ? 0 : 1));
  const favourites = useStore((s) => s.data.favourites);
  const readToday = useStore((s) => s.readWisdom);
  const toggleFavourite = useStore((s) => s.toggleFavourite);
  const saved = !!favourites[`k${kural.number}`] && !favourites[`k${kural.number}`].deleted;
  const favs = useMemo(() => live(favourites).sort((a, b) => b.at - a.at), [favourites]);

  useEffect(() => {
    readToday(today.number);
  }, [readToday, today.number]);

  const results = useMemo(() => {
    if (query.trim()) return searchKurals(query);
    if (chapter) return Array.from({ length: 10 }, (_, k) => (chapter - 1) * 10 + k + 1);
    return [];
  }, [query, chapter]);

  const share = () => Share.share({ message: shareText(kural) }).catch(() => {});

  return (
    <Screen header={<Header title="Daily wisdom" subtitle="இன்றைய குறள் · Kural of the day" />} palette={['#B8862F', '#7B4CFF', '#1A9E86']}>
      <Animated.View key={kural.number} entering={kural.number === today.number ? FadeInDown.springify() : FlipInYLeft.springify().damping(16)}>
        <KuralCard kural={kural} badge={kural.number === today.number ? 'இன்றைய குறள்' : 'திருக்குறள்'} />
      </Animated.View>

      <View style={styles.actions}>
        <Tap onPress={() => toggleFavourite(kural.number)} style={[styles.action, saved && { borderColor: colors.amber + '88', backgroundColor: colors.amber + '18' }]} accessibilityLabel={saved ? 'Remove from favourites' : 'Save to favourites'}>
          <Icon name={saved ? 'bookmark' : 'bookmark-outline'} size={20} color={saved ? colors.amber : colors.text} />
          <T variant="small">{saved ? 'Saved' : 'Save'}</T>
        </Tap>
        <Tap onPress={share} style={styles.action} accessibilityLabel="Share this kural">
          <Icon name="share-social-outline" size={20} color={colors.text} />
          <T variant="small">Share</T>
        </Tap>
        <Tap onPress={() => setKural(randomKural(kural.number))} style={styles.action} feedback="firm" accessibilityLabel="Show another kural">
          <Icon name="shuffle" size={20} color={colors.text} />
          <T variant="small">Another</T>
        </Tap>
        {kural.number !== today.number && (
          <Tap onPress={() => setKural(today)} style={styles.action} accessibilityLabel="Back to today's kural">
            <Icon name="sunny-outline" size={20} color={colors.text} />
            <T variant="small">Today</T>
          </Tap>
        )}
      </View>

      <Animated.View entering={FadeInDown.delay(250).springify()}>
        <Section title="Saying of the day">
          <SayingCard saying={saying} />
        </Section>
      </Animated.View>

      {favs.length > 0 && (
        <Section title={`Your kurals · ${favs.length}`}>
          <View style={styles.chips}>
            {favs.map((f) => (
              <Chip key={f.id} label={`குறள் ${f.number}`} onPress={() => router.push(`/kural/${f.number}`)} />
            ))}
          </View>
        </Section>
      )}

      <Section title="Explore all 1,330 kurals">
        <Field icon="search" placeholder="Search Tamil, English, or a number (1–1330)" value={query} onChangeText={(t) => { setQuery(t); setChapter(null); }} autoCorrect={false} />
        {!query.trim() && (
          <View style={styles.chips}>
            {Object.entries(STUDY_CHAPTERS).map(([n, c]) => (
              <Chip key={n} label={`${c.ta}`} selected={chapter === Number(n)} onPress={() => setChapter(chapter === Number(n) ? null : Number(n))} />
            ))}
          </View>
        )}
        {results.length > 0 ? (
          <Glass padded={false}>
            {results.map((n, i) => {
              const k = getKural(n);
              return (
                <Tap key={n} onPress={() => router.push(`/kural/${n}`)} style={[styles.row, i > 0 && styles.divider]}>
                  <View style={styles.num}>
                    <T variant="small" color="#FFD27A">{n}</T>
                  </View>
                  <View style={{ flex: 1 }}>
                    <T style={{ fontFamily: fonts.tamil, fontSize: 15, lineHeight: 25, color: colors.text }} numberOfLines={2}>{k.line1} {k.line2}</T>
                    <T variant="small" color={colors.textFaint} numberOfLines={1}>{k.meaning}</T>
                  </View>
                </Tap>
              );
            })}
          </Glass>
        ) : query.trim() ? (
          <T variant="small" color={colors.textFaint} center>No kural matches “{query.trim()}”. Try another word or a number.</T>
        ) : (
          <T variant="small" color={colors.textFaint} center>Pick a chapter above or search, then tap a kural to read it.</T>
        )}
      </Section>

      <Button label="Back to studying" variant="secondary" icon="book-outline" onPress={() => router.back()} />
      <T variant="small" color={colors.textFaint} center>
        Thirukkural by Thiruvalluvar. English verse by G. U. Pope; meanings by Drew and Lazarus.
      </T>
      <Confetti fire={burst} />
    </Screen>
  );
}

const styles = StyleSheet.create({
  actions: { flexDirection: 'row', gap: space.sm },
  action: { flex: 1, alignItems: 'center', gap: 4, paddingVertical: space.md, borderRadius: radius.md, backgroundColor: colors.surface, borderWidth: 1, borderColor: colors.border },
  chips: { flexDirection: 'row', flexWrap: 'wrap', gap: space.sm },
  row: { flexDirection: 'row', alignItems: 'center', gap: space.md, padding: space.md },
  divider: { borderTopWidth: StyleSheet.hairlineWidth, borderTopColor: colors.border },
  num: { width: 44, height: 44, borderRadius: 12, alignItems: 'center', justifyContent: 'center', backgroundColor: 'rgba(255,210,122,0.10)' },
});
