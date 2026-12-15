import { useEffect, useRef } from 'react';
import { Card, Empty } from 'antd';

export type Sample = {
  sampledAt: number;
  attempts: number | null;
  errors: number | null;
  timed: number | null;
  totalMillis: number | null;
  maxMillis: number | null;
};

type Point = { at: number; values: (number | null)[] };
type Series = { label: string; color: string };
const runs: Series[] = [{ label: '开始次数', color: '#6b3ac2' }, { label: '异常次数', color: '#bd4c45' }];
const duration: Series[] = [{ label: '区间平均耗时', color: '#0e8271' }, { label: 'Timer 窗口最大值', color: '#8159c3' }];
const clock = (at: number) => new Date(at).toLocaleTimeString('zh-CN', { hour12: false });

function increment(current: number | null, previous: number | null) {
  if (current == null || previous == null || current < previous) return null;
  return current - previous;
}

function Trend({ title, points, series, unit }: { title: string; points: Point[]; series: Series[]; unit: string }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const values = points.flatMap(point => point.values).filter(value => value != null);
  const maximum = Math.max(1, Math.ceil(Math.max(0, ...values) / 4) * 4);
  const first = points[0]?.at;
  const last = points.at(-1)?.at;
  useEffect(() => {
    const element = canvas.current;
    if (!element || first == null || last == null) return;
    const draw = () => {
      const width = element.clientWidth;
      if (width < 64) return;
      const height = 142;
      const density = window.devicePixelRatio || 1;
      element.width = Math.round(width * density);
      element.height = Math.round(height * density);
      const ctx = element.getContext('2d');
      if (!ctx) return;
      ctx.scale(density, density);
      const left = Math.max(36, String(maximum).length * 7 + 12);
      const top = 12, bottom = height - 14, right = width - 8;
      ctx.font = '11px sans-serif';
      ctx.fillStyle = '#68627a';
      for (let tick = 0; tick <= 4; tick++) {
        const y = bottom - (bottom - top) * tick / 4;
        ctx.strokeStyle = '#eae5f1';
        ctx.beginPath(); ctx.moveTo(left, y); ctx.lineTo(right, y); ctx.stroke();
        ctx.fillText(String(maximum * tick / 4), 2, y + 4);
      }
      series.forEach(({ color }, index) => {
        ctx.strokeStyle = color;
        ctx.lineWidth = 2;
        ctx.beginPath();
        let connected = false;
        points.forEach(point => {
          const value = point.values[index];
          if (value == null) { connected = false; return; }
          const x = left + (point.at - first) * (right - left) / Math.max(1, last - first);
          const y = bottom - value * (bottom - top) / maximum;
          if (connected) ctx.lineTo(x, y);
          else { ctx.moveTo(x - 1.5, y); ctx.lineTo(x + 1.5, y); ctx.moveTo(x, y); }
          connected = true;
        });
        ctx.stroke();
      });
    };
    draw();
    const observer = new ResizeObserver(draw);
    observer.observe(element);
    return () => observer.disconnect();
  }, [first, last, maximum, points, series]);

  return <Card size="small" title={title} extra={unit}>
    <div className="schedule-chart-legend">{series.map((entry, index) => {
      const lastValue = points.at(-1)?.values[index];
      return <span key={entry.label}><i style={{ background: entry.color }} />{entry.label}
        <strong>{lastValue == null ? '—' : Number(lastValue.toFixed(2)).toLocaleString('zh-CN')}</strong></span>;
    })}</div>
    {values.length > 0 && first != null && last != null
      ? <><canvas ref={canvas} role="img" aria-label={title + '，单位' + unit}/>
        <div className="schedule-chart-axis"><span>{clock(first)}</span><span>{clock(last)}</span></div></>
      : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="等待可用的指标样本" />}
  </Card>;
}

export default function ScheduleCharts({ samples }: { samples: Sample[] }) {
  const countPoints = samples.slice(1).map((sample, i) => ({
    at: sample.sampledAt,
    values: [increment(sample.attempts, samples[i].attempts), increment(sample.errors, samples[i].errors)],
  }));
  const latencyPoints = samples.map((sample, i) => {
    const prior = samples[i - 1];
    const timed = prior ? increment(sample.timed, prior.timed) : null;
    const total = prior ? increment(sample.totalMillis, prior.totalMillis) : null;
    return { at: sample.sampledAt, values: [timed && total != null ? total / timed : null, sample.maxMillis] };
  });
  return <div className="schedule-charts">
    <Trend title="执行与异常趋势" series={runs} points={countPoints} unit="次 / 采样间隔" />
    <Trend title="执行耗时趋势" series={duration} points={latencyPoints} unit="毫秒" />
  </div>;
}
