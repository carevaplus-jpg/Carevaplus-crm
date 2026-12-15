import { LinearGradient } from 'expo-linear-gradient';
import { useState } from 'react';
import { StyleSheet, View } from 'react-native';
import Animated, { FadeInDown, LinearTransition } from 'react-native-reanimated';

import { booksFor, NCERT_CHOOSER, type NcertBook } from '@/data/books';
import type { ClassLevel } from '@/data/syllabus';
import { openBook } from '@/lib/books';
import { useStore } from '@/store';
import { colors, fonts, space } from '@/theme/tokens';
import { Glass, Header, Icon, Screen, Segmented, Shimmer, Tap, T } from '@/ui';

function BookCard({ b, index }: { b: NcertBook; index: number }) {
  return (
    <Animated.View entering={FadeInDown.delay(60 + index * 45).springify().damping(17)} layout={LinearTransition.springify()} style={styles.cell}>
      <Tap onPress={() => openBook(b)} feedback="soft" accessibilityLabel={`Open ${b.title}${b.part ? ' ' + b.part : ''} on NCERT's website`}>
        <View style={styles.cover}>
          <LinearGradient colors={b.colors} start={{ x: 0, y: 0 }} end={{ x: 1, y: 1 }} style={StyleSheet.absoluteFill} />
          <View style={styles.spine} />
          <Shimmer radius={14} every={5200 + index * 300} color="rgba(255,255,255,0.16)" />
          <Icon name={b.icon} size={30} color="rgba(255,255,255,0.95)" />
          <T style={[styles.coverTitle, b.title.length > 16 && { fontSize: 15, lineHeight: 19 }]} numberOfLines={4}>{b.title}</T>
          {b.part && <T style={styles.coverPart}>{b.part}</T>}
        </View>
        <View style={{ paddingTop: space.sm, gap: 2 }}>
          <T variant="bodyStrong" numberOfLines={1}>{b.subject}</T>
          <T variant="small" color={colors.textFaint} numberOfLines={2}>
            {b.code ? `${b.chapters} chapters · opens on NCERT` : `Opens NCERT's list: ${b.hint}`}
          </T>
        </View>
      </Tap>
    </Animated.View>
  );
}

export default function Library() {
  const mine = useStore((s) => s.profile?.classLevel ?? 9);
  const [level, setLevel] = useState<ClassLevel>(mine);
  const books = booksFor(level);
  return (
    <Screen header={<Header title="NCERT Library" subtitle="Official books, free to read" />} palette={['#FFB84D', '#8B6CFF', '#3FE0B8']}>
      <Segmented<'8' | '9'> value={String(level) as '8' | '9'} onChange={(v) => setLevel(Number(v) as ClassLevel)} options={[{ value: '8', label: 'Class 8' }, { value: '9', label: 'Class 9' }]} />
      <View style={styles.grid} key={level}>
        {books.map((b, i) => (
          <BookCard key={b.id} b={b} index={i} />
        ))}
      </View>
      <Glass style={{ flexDirection: 'row', gap: space.md, alignItems: 'flex-start' }}>
        <Icon name="shield-checkmark-outline" size={20} color={colors.mint} />
        <T variant="small" color={colors.textDim} style={{ flex: 1 }}>
          Books open on NCERT&apos;s official site ({NCERT_CHOOSER.replace('https://', '').replace('/textbook.php', '')}), where every chapter is free to read and download. NCERT owns the copyright, so Vidya links to the real books instead of copying them. Hindi-medium editions are on the same site.
        </T>
      </Glass>
    </Screen>
  );
}

const styles = StyleSheet.create({
  grid: { flexDirection: 'row', flexWrap: 'wrap', gap: space.md },
  cell: { width: '47%', flexGrow: 1, maxWidth: '48.5%' },
  cover: { aspectRatio: 0.74, borderRadius: 14, overflow: 'hidden', padding: space.md, paddingLeft: space.lg + 4, justifyContent: 'flex-end', gap: 6 },
  spine: { position: 'absolute', left: 0, top: 0, bottom: 0, width: 10, backgroundColor: 'rgba(0,0,0,0.22)' },
  coverTitle: { fontFamily: fonts.display, fontSize: 19, lineHeight: 23, color: '#fff', letterSpacing: -0.3 },
  coverPart: { fontFamily: fonts.bodySemi, fontSize: 12, color: 'rgba(255,255,255,0.85)', textTransform: 'uppercase', letterSpacing: 1 },
});
