import { router } from 'expo-router';
import { useMemo, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import Animated, { FadeInDown, LinearTransition, ZoomIn } from 'react-native-reanimated';

import { useStore } from '@/store';
import { live, useMySubjects } from '@/store/selectors';
import { colors, fonts, radius, space } from '@/theme/tokens';
import { Button, Confetti, Empty, Glass, Header, Icon, Pill, QuestionRunner, Screen, Tap, T, type RunnerQuestion, type RunnerResult } from '@/ui';

export default function Mistakes() {
  const mistakes = useStore((s) => s.data.mistakes);
  const trackAnswers = useStore((s) => s.trackAnswers);
  const subjects = useMySubjects();
  const list = useMemo(() => live(mistakes).sort((a, b) => b.wrong - a.wrong || b.lastAt - a.lastAt), [mistakes]);
  const [open, setOpen] = useState<string | null>(null);
  const [run, setRun] = useState<RunnerQuestion[] | null>(null);
  const [summary, setSummary] = useState<{ fixed: number; total: number } | null>(null);
  const [burst, setBurst] = useState(0);

  const subjectOf = (id: string) => subjects.find((s) => s.id === id);

  const start = () => {
    const qs = list.slice(0, 10).map((m) => {
      const s = subjectOf(m.subjectId);
      return {
        question: { id: m.id, chapterId: m.chapterId, q: m.q, options: m.options, answer: m.answer, explain: m.explain },
        subjectId: m.subjectId,
        label: s ? s.name : 'Retry',
        color: s?.color,
      };
    });
    setSummary(null);
    setRun(qs);
  };

  const finish = (results: RunnerResult[]) => {
    const before = useStore.getState().data.mistakes;
    trackAnswers(results.map((r) => ({ question: r.question, subjectId: r.subjectId, correct: r.correct })));
    const after = useStore.getState().data.mistakes;
    const fixed = results.filter((r) => before[r.question.id] && !before[r.question.id].deleted && after[r.question.id]?.deleted).length;
    setRun(null);
    setSummary({ fixed, total: results.length });
    if (fixed > 0) setBurst(Date.now());
  };

  if (run) {
    return (
      <Screen scroll={false} header={<Header title="Fix my mistakes" onBack={() => setRun(null)} />} palette={['#FF5D6C', '#8B6CFF', '#3FE0B8']}>
        <QuestionRunner questions={run} onFinish={finish} />
      </Screen>
    );
  }

  return (
    <Screen header={<Header title="Mistake book" subtitle="Wrong answers, ready to fix" />} palette={['#FF5D6C', '#8B6CFF', '#3FE0B8']}>
      {summary && (
        <Animated.View entering={ZoomIn.springify().damping(13)}>
          <Glass tint="rgba(63,224,160,0.16)" style={{ flexDirection: 'row', alignItems: 'center', gap: space.md }}>
            <Icon name={summary.fixed ? 'sparkles' : 'refresh'} size={24} color={colors.success} />
            <T variant="bodyStrong" style={{ flex: 1 }}>
              {summary.fixed
                ? `${summary.fixed} mistake${summary.fixed === 1 ? '' : 's'} fixed for good! Each one leaves the book after 2 right answers in a row.`
                : 'Round done. Get each one right twice in a row to clear it.'}
            </T>
          </Glass>
        </Animated.View>
      )}

      {list.length === 0 ? (
        <Empty icon="checkmark-done-outline" title="Nothing to fix" body="When you miss a quiz or challenge question, it lands here. Answer it right twice in a row and it leaves the book.">
          <Button label="Take today's challenge" icon="flash" onPress={() => router.push('/challenge')} />
        </Empty>
      ) : (
        <>
          <Glass glow="rgba(255,93,108,0.3)" tint="rgba(255,93,108,0.12)" style={{ gap: space.md }}>
            <View style={{ flexDirection: 'row', alignItems: 'flex-end', gap: space.md }}>
              <T style={{ fontFamily: fonts.display, fontSize: 44, lineHeight: 48, color: colors.text }}>{list.length}</T>
              <T variant="body" color={colors.textDim} style={{ flex: 1, paddingBottom: 6 }}>question{list.length === 1 ? '' : 's'} to fix</T>
            </View>
            <Button label={`Fix ${Math.min(10, list.length)} now`} icon="construct-outline" onPress={start} size="lg" />
          </Glass>

          <View style={{ gap: space.sm }}>
            {list.map((m, i) => {
              const s = subjectOf(m.subjectId);
              const shown = open === m.id;
              return (
                <Animated.View key={m.id} entering={FadeInDown.delay(Math.min(i, 10) * 50).springify()} layout={LinearTransition.springify()}>
                  <Tap onPress={() => setOpen(shown ? null : m.id)} style={styles.item}>
                    <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm }}>
                      <Pill label={s?.name ?? 'Quiz'} color={s?.color ?? colors.textDim} />
                      <Pill label={`missed ${m.wrong}×`} color={colors.danger} />
                      {m.rightStreak > 0 && <Pill label="1 more right to clear" color={colors.success} />}
                    </View>
                    <T variant="bodyStrong">{m.q}</T>
                    {shown ? (
                      <Animated.View entering={FadeInDown.springify()} style={{ gap: 4 }}>
                        <T variant="small" color={colors.success}>Answer: {m.options[m.answer]}</T>
                        <T variant="small" color={colors.textDim}>{m.explain}</T>
                      </Animated.View>
                    ) : (
                      <T variant="small" color={colors.textFaint}>Tap to see the answer</T>
                    )}
                  </Tap>
                </Animated.View>
              );
            })}
          </View>
        </>
      )}
      <Confetti fire={burst} />
    </Screen>
  );
}

const styles = StyleSheet.create({
  item: { gap: space.sm, padding: space.lg, borderRadius: radius.lg, backgroundColor: 'rgba(16,17,32,0.6)', borderWidth: 1, borderColor: colors.border },
});
