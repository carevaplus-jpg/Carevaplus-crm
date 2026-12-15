import { useEffect, useMemo } from 'react';
import { StyleSheet, useWindowDimensions, View } from 'react-native';
import Animated, { Easing, useAnimatedStyle, useSharedValue, withTiming, type SharedValue } from 'react-native-reanimated';

const PALETTE = ['#8B6CFF', '#4F8BFF', '#3FE0B8', '#FFB84D', '#FF6B95', '#FFFFFF'];

interface Bit {
  vx: number;
  vy: number;
  spin: number;
  size: number;
  color: string;
  round: boolean;
  delay: number;
}

function Piece({ b, t, ox, oy }: { b: Bit; t: SharedValue<number>; ox: number; oy: number }) {
  const style = useAnimatedStyle(() => {
    const p = Math.max(0, t.value - b.delay) / (1 - b.delay);
    const x = ox + b.vx * p;
    const y = oy + b.vy * p + 900 * p * p;
    return {
      opacity: p <= 0 ? 0 : 1 - p * p,
      transform: [{ translateX: x }, { translateY: y }, { rotate: `${b.spin * p}deg` }, { scaleY: 0.6 + 0.4 * Math.cos(p * 18 + b.spin) }],
    };
  });
  return (
    <Animated.View
      style={[
        { position: 'absolute', left: 0, top: 0, width: b.size, height: b.round ? b.size : b.size * 0.45, backgroundColor: b.color, borderRadius: b.round ? b.size / 2 : 2 },
        style,
      ]}
    />
  );
}

/** Tiny deterministic PRNG so each burst's pattern is pure for a given `fire` value. */
function prng(seed: number) {
  let a = (seed * 2654435761) >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** A burst of confetti. Change `fire` to launch again; 0 keeps it idle. */
export function Confetti({ fire, count = 46, origin }: { fire: number; count?: number; origin?: { x: number; y: number } }) {
  const { width, height } = useWindowDimensions();
  const t = useSharedValue(0);
  const bits = useMemo<Bit[]>(() => {
    const rnd = prng(fire || 1);
    return Array.from({ length: count }, (_, i) => {
        const angle = -Math.PI / 2 + (rnd() - 0.5) * Math.PI * 1.1;
        const speed = 380 + rnd() * 520;
        return {
          vx: Math.cos(angle) * speed,
          vy: Math.sin(angle) * speed,
          spin: (rnd() - 0.5) * 1080,
          size: 7 + rnd() * 7,
          color: PALETTE[i % PALETTE.length],
          round: rnd() < 0.35,
        delay: rnd() * 0.12,
      };
    });
  }, [count, fire]);
  useEffect(() => {
    if (!fire) return;
    t.set(0);
    t.set(withTiming(1, { duration: 2400, easing: Easing.out(Easing.quad) }));
  }, [fire, t]);
  if (!fire) return null;
  const ox = origin?.x ?? width / 2;
  const oy = origin?.y ?? height * 0.42;
  return (
    <View pointerEvents="none" style={[StyleSheet.absoluteFill, { zIndex: 50 }]}>
      {bits.map((b, i) => (
        <Piece key={`${fire}-${i}`} b={b} t={t} ox={ox} oy={oy} />
      ))}
    </View>
  );
}
