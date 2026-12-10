import { Empty } from 'antd';
import { useEffect, useMemo, useRef, useState } from 'react';
import { clock, dayClock, display, metrics, metricValue, type Metric, type Point, type Trend } from './data';

const inset = { left: 47, right: 19, top: 17, bottom: 31 };
type Sample = { point: Point; value: number };

/**
 * 画出窗口值和缺报间隔，并从同一批数据提供悬停与键盘查看。
 *
 * @param props 趋势数据、指标和可选图表高度样式
 * @returns 可随工作区宽度调整的趋势图
 */
export default function TrendChart({ trend, metric, compact = false }: { trend?: Trend; metric: Metric; compact?: boolean }) {
  const box = useRef<HTMLDivElement>(null);
  const canvas = useRef<HTMLCanvasElement>(null);
  const [size, setSize] = useState({ width: 0, height: 0 });
  const [active, setActive] = useState<number | null>(null);
  const samples = useMemo(() => {
    if (!trend || trend.stepMillis <= 0) return [];
    return trend.points.flatMap(point => {
      const value = metricValue(point, metric, trend.stepMillis);
      return value == null || !Number.isFinite(value) ? [] : [{ point, value }];
    });
  }, [trend, metric]);
  const selected = samples.find(sample => sample.point.slotAt === active);

  useEffect(() => {
    if (!box.current) return;
    const observer = new ResizeObserver(([entry]) => {
      const { width, height } = entry.contentRect;
      setSize({ width, height });
    });
    observer.observe(box.current);
    return () => observer.disconnect();
  }, []);

  useEffect(() => {
    if (!canvas.current || !trend || !samples.length || size.width <= inset.left + inset.right) return;
    const ratio = window.devicePixelRatio || 1;
    canvas.current.width = Math.round(size.width * ratio);
    canvas.current.height = Math.round(size.height * ratio);
    const context = canvas.current.getContext('2d');
    if (!context) return;
    context.scale(ratio, ratio);
    draw(context, size, trend, samples, metric, selected);
  }, [size, trend, samples, metric, selected]);

  return <div className={`trend-plot${compact ? ' compact' : ''}`} ref={box}>
    {trend && samples.length > 0 ? <>
      <canvas
        ref={canvas}
        tabIndex={0}
        role="img"
        aria-label={`${metrics[metric].label}趋势，使用左右方向键切换采样点`}
        onPointerMove={event => {
          const plotWidth = size.width - inset.left - inset.right;
          if (plotWidth <= 0) return;
          const x = event.clientX - event.currentTarget.getBoundingClientRect().left - inset.left;
          const time = trend.from + (trend.to - trend.from) * x / plotWidth;
          const nearest = trend.from + Math.round((time - trend.from) / trend.stepMillis) * trend.stepMillis;
          setActive(nearest);
        }}
        onPointerLeave={() => setActive(null)}
        onBlur={() => setActive(null)}
        onKeyDown={event => {
          if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
          event.preventDefault();
          const current = samples.findIndex(sample => sample.point.slotAt === active);
          const next = current < 0 ? (event.key === 'ArrowLeft' ? samples.length - 1 : 0)
            : Math.max(0, Math.min(samples.length - 1, current + (event.key === 'ArrowLeft' ? -1 : 1)));
          setActive(samples[next].point.slotAt);
        }}
      />
      {selected && <div className="chart-tooltip" role="status">
        <span>{dayClock.format(selected.point.slotAt)}</span>
        <strong>{display(selected.value, metrics[metric].unit)}</strong>
        <span>{selected.point.reportedInstances} 个上报实例</span>
      </div>}
    </> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={
      trend?.points.length ? '没有该指标的有效样本' : '该时间范围内没有上报数据'
    } />}
  </div>;
}

/**
 * 绘制时间轴和数值轴，每段曲线由连续窗口组成，缺失窗口处保留断点。
 *
 * @param ctx 已按屏幕分辨率缩放的画布上下文
 * @param size 画布的 CSS 像素尺寸
 * @param trend 已归一化的起止时间和窗口步长
 * @param samples 当前指标中可绘制的采样点
 * @param metric 决定颜色与数值轴范围的指标
 * @param selected 悬停或键盘选中的点
 */
function draw(ctx: CanvasRenderingContext2D, size: { width: number; height: number }, trend: Trend,
              samples: Sample[], metric: Metric, selected?: Sample) {
  const { width, height } = size;
  const { left, top } = inset;
  const right = width - inset.right;
  const bottom = height - inset.bottom;
  const percent = metric === 'success' || metric === 'failure';
  const max = percent ? 100 : Math.max(1, ...samples.map(sample => sample.value)) * 1.12;
  const posX = (time: number) => left + (right - left) * (time - trend.from) / (trend.to - trend.from);
  const posY = (value: number) => bottom - (bottom - top) * value / max;
  ctx.font = '11px system-ui, sans-serif';
  ctx.fillStyle = '#665d74';
  ctx.strokeStyle = '#eee9f3';
  for (let i = 0; i <= 4; i++) {
    const value = max * i / 4;
    const y = posY(value);
    ctx.beginPath();
    ctx.moveTo(left, y);
    ctx.lineTo(right, y);
    ctx.stroke();
    ctx.fillText(display(value, percent ? '%' : ''), 1, y + 4, left - 8);
  }
  const timeFormat = trend.to - trend.from >= 86_400_000 ? dayClock : clock;
  const tickCount = width >= 720 ? 6 : width >= 470 ? 4 : 2;
  for (let tick = 0; tick <= tickCount; tick++) {
    const time = trend.from + (trend.to - trend.from) * tick / tickCount;
    const label = timeFormat.format(time);
    const labelWidth = ctx.measureText(label).width;
    const x = Math.max(left, Math.min(right - labelWidth, posX(time) - labelWidth / 2));
    ctx.fillText(label, x, height - 8);
  }

  const color = metrics[metric].color;
  const sections: Sample[][] = [];
  for (const sample of samples) {
    const latest = sections.at(-1);
    if (!latest || sample.point.slotAt - latest[latest.length - 1].point.slotAt !== trend.stepMillis) {
      sections.push([sample]);
    } else {
      latest.push(sample);
    }
  }
  const fill = ctx.createLinearGradient(0, top, 0, bottom);
  fill.addColorStop(0, color + '30');
  fill.addColorStop(1, color + '02');
  ctx.lineWidth = 2;
  ctx.lineJoin = 'round';
  for (const section of sections) {
    const first = section[0];
    const last = section[section.length - 1];
    if (section.length === 1) {
      ctx.beginPath();
      ctx.arc(posX(first.point.slotAt), posY(first.value), 2.8, 0, Math.PI * 2);
      ctx.fillStyle = color;
      ctx.fill();
      continue;
    }
    ctx.beginPath();
    ctx.moveTo(posX(first.point.slotAt), posY(first.value));
    for (const sample of section.slice(1)) ctx.lineTo(posX(sample.point.slotAt), posY(sample.value));
    ctx.strokeStyle = color;
    ctx.stroke();
    ctx.lineTo(posX(last.point.slotAt), bottom);
    ctx.lineTo(posX(first.point.slotAt), bottom);
    ctx.closePath();
    ctx.fillStyle = fill;
    ctx.fill();
  }
  if (selected) {
    const x = posX(selected.point.slotAt);
    const y = posY(selected.value);
    ctx.beginPath();
    ctx.moveTo(x, top);
    ctx.lineTo(x, bottom);
    ctx.lineWidth = 1;
    ctx.setLineDash([4, 4]);
    ctx.strokeStyle = color;
    ctx.stroke();
    ctx.setLineDash([]);
    ctx.beginPath();
    ctx.arc(x, y, 4, 0, 2 * Math.PI);
    ctx.fillStyle = color;
    ctx.fill();
  }
}
