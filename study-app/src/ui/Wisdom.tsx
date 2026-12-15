import { LinearGradient } from 'expo-linear-gradient';
import { useEffect, useState, type ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';
import Animated, { Easing, FadeIn, FadeInDown, useAnimatedStyle, useSharedValue, withRepeat, withTiming } from 'react-native-reanimated';

import { chapterName, SAYING_SOURCE, type Kural, type Saying } from '@/data/wisdom';
import { colors, fonts, radius, space } from '@/theme/tokens';

import { Pill } from './Chip';
import { Tap } from './Pressable';
import { Shimmer } from './Shimmer';
import { T } from './Text';

const GOLD = ['#FFD27A', '#FF8FB1', '#A98BFF', '#5FE3C4', '#FFD27A'] as const;

/** A slowly rotating gradient ring around its content: the "living" border of the wisdom cards. */
export function GlowBorder({ children, r = radius.xl, palette = GOLD, width = 1.6 }: { children: ReactNode; r?: number; palette?: readonly string[]; width?: number }) {
  const [size, setSize] = useState({ w: 0, h: 0 });
  const t = useSharedValue(0);
  useEffect(() => {
    t.set(withRepeat(withTiming(1, { duration: 9000, easing: Easing.linear }), -1, false));
  }, [t]);
  const spin = useAnimatedStyle(() => ({ transform: [{ rotate: `${t.value * 360}deg` }] }));
  const d = Math.hypot(size.w, size.h) * 1.1;
  return (
    <View onLayout={(e) => setSize({ w: e.nativeEvent.layout.width, h: e.nativeEvent.layout.height })} style={[styles.ring, { borderRadius: r, padding: width }]}>
      {d > 0 && (
        <Animated.View pointerEvents="none" style={[{ position: 'absolute', width: d, height: d, left: (size.w - d) / 2, top: (size.h - d) / 2 }, spin]}>
          <LinearGradient colors={[...palette] as [string, string, ...string[]]} start={{ x: 0, y: 0 }} end={{ x: 1, y: 1 }} style={StyleSheet.absoluteFill} />
        </Animated.View>
      )}
      <View style={[styles.inner, { borderRadius: r - width }]}>{children}</View>
    </View>
  );
}

/** Tamil words that rise into place one after another, like ink settling on palm leaf. */
export function RevealWords({ text, delay = 0, step = 85, size = 19, color = colors.text }: { text: string; delay?: number; step?: number; size?: number; color?: string }) {
  const words = text.split(' ');
  return (
    <View style={styles.words}>
      {words.map((w, i) => (
        <Animated.Text
          key={`${w}-${i}`}
          entering={FadeInDown.delay(delay + i * step).springify().damping(15)}
          style={{ fontFamily: fonts.tamilStrong, fontSize: size, lineHeight: size * 1.7, color }}>
          {w}
          {i < words.length - 1 ? ' ' : ''}
        </Animated.Text>
      ))}
    </View>
  );
}

export function KuralCard({ kural, compact = false, onPress, badge, footer }: { kural: Kural; compact?: boolean; onPress?: () => void; badge?: string; footer?: ReactNode }) {
  const ch = chapterName(kural.chapter);
  const size = compact ? 16 : 18;
  const words1 = kural.line1.split(' ').length;
  const body = (
    <GlowBorder>
      <LinearGradient colors={['rgba(255,210,122,0.10)', 'rgba(169,139,255,0.06)', 'rgba(16,17,32,0.2)']} start={{ x: 0, y: 0 }} end={{ x: 1, y: 1 }} style={[StyleSheet.absoluteFill, { borderRadius: radius.xl }]} />
      <Shimmer radius={radius.xl} color="rgba(255,226,170,0.10)" />
      <View style={{ padding: compact ? space.lg : space.xl, gap: compact ? space.sm : space.md }}>
        <View style={styles.headRow}>
          <T variant="micro" color="#FFD27A" style={styles.tamilMicro}>{badge ?? 'திருக்குறள்'} · {kural.number}</T>
          <Pill label={ch ? `${ch.ta} · ${ch.en}` : `${kural.paal.ta} · அதிகாரம் ${kural.chapter}`} color={colors.textDim} />
        </View>
        <View key={kural.number}>
          <RevealWords text={kural.line1} size={size} />
          <RevealWords text={kural.line2} size={size} delay={words1 * 85} />
        </View>
        {!compact && (
          <Animated.View entering={FadeIn.delay(900)}>
            <T variant="small" color={colors.textFaint} style={{ fontStyle: 'italic' }}>{kural.translit}</T>
          </Animated.View>
        )}
        <Animated.View entering={FadeIn.delay(compact ? 600 : 1100)} style={{ gap: space.sm }}>
          <T variant={compact ? 'small' : 'body'} color={colors.textDim} numberOfLines={compact ? 3 : undefined}>{kural.meaning}</T>
          {!compact && (
            <View style={styles.verse}>
              <T variant="small" color={colors.textFaint} style={{ fontStyle: 'italic' }}>“{kural.verse}”</T>
              <T variant="micro" color={colors.textFaint} style={{ marginTop: 4 }}>G. U. Pope</T>
            </View>
          )}
        </Animated.View>
        {footer}
      </View>
    </GlowBorder>
  );
  if (!onPress) return body;
  return (
    <Tap onPress={onPress} accessibilityLabel={`Thirukkural ${kural.number}. ${kural.meaning}`}>
      {body}
    </Tap>
  );
}

export function SayingCard({ saying, compact = false }: { saying: Saying; compact?: boolean }) {
  return (
    <View style={[styles.saying, compact && { padding: space.md }]}>
      <T style={styles.quoteMark}>“</T>
      <View style={{ flex: 1, gap: 4 }}>
        <T variant="micro" color={colors.mint} style={styles.tamilMicro}>{SAYING_SOURCE[saying.source]}</T>
        <T style={{ fontFamily: fonts.tamilStrong, fontSize: compact ? 16 : 18, lineHeight: compact ? 26 : 30, color: colors.text }}>{saying.ta}</T>
        <T variant="small" color={colors.textDim}>{saying.en}</T>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  ring: { overflow: 'hidden', backgroundColor: 'rgba(255,255,255,0.06)' },
  inner: { overflow: 'hidden', backgroundColor: '#0C0C18' },
  headRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: space.sm, flexWrap: 'wrap' },
  words: { flexDirection: 'row', flexWrap: 'wrap' },
  verse: { borderLeftWidth: 2, borderLeftColor: 'rgba(255,210,122,0.4)', paddingLeft: space.md, marginTop: space.xs },
  saying: { flexDirection: 'row', gap: space.md, padding: space.lg, borderRadius: radius.lg, backgroundColor: 'rgba(63,224,184,0.07)', borderWidth: 1, borderColor: 'rgba(63,224,184,0.22)' },
  // Tamil letters break apart with letter-spacing or forced case, so micro labels drop both.
  tamilMicro: { letterSpacing: 0, textTransform: 'none', fontSize: 12 },
  quoteMark: { fontFamily: fonts.display, fontSize: 44, lineHeight: 48, color: colors.mint, marginTop: -6 },
});
