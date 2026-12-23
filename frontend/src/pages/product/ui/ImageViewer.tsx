import { Box, Group, Text, UnstyledButton } from '@mantine/core';
import { IconX } from '@tabler/icons-react';
import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { PointerEvent as ReactPointerEvent, WheelEvent as ReactWheelEvent } from 'react';

import { CircleIconButton } from '../../../shared/ui/CircleIconButton';

interface ImageViewerProps {
  images: string[];
  alt: string;
  initialIndex: number;
  onIndexChange: (index: number) => void;
  onClose: () => void;
}

interface Point {
  x: number;
  y: number;
}

interface View {
  s: number;
  x: number;
  y: number;
}

type Mode = 'idle' | 'swipe' | 'pan' | 'pinch';

const MAX_SCALE = 4;
const DOUBLE_TAP_SCALE = 2.5;
const DOUBLE_TAP_MS = 300;
const DOUBLE_TAP_DISTANCE = 30;
const TAP_MOVE_PX = 10;
const SLIDE_MS = 250;
const ZOOM_MS = 220;
const FLING_SPEED = 0.3;
const ZOOMED = 1.01;

const clamp = (value: number, min: number, max: number) => Math.min(max, Math.max(min, value));
const identity = (): View => ({ s: 1, x: 0, y: 0 });

export function ImageViewer({ images, alt, initialIndex, onIndexChange, onClose }: ImageViewerProps) {
  const lastIndex = images.length - 1;
  const [index, setIndex] = useState(() => clamp(initialIndex, 0, lastIndex));
  const indexRef = useRef(index);

  const wheelRef = useRef({ accX: 0, lockedUntil: 0 });
  const viewportRef = useRef<HTMLDivElement>(null);
  const stripRef = useRef<HTMLDivElement>(null);
  const imgRefs = useRef<(HTMLImageElement | null)[]>([]);
  const naturalSizes = useRef<Record<number, { w: number; h: number }>>({});

  const view = useRef<View>(identity());
  const pointers = useRef(new Map<number, Point>());
  const lastTap = useRef({ t: 0, x: 0, y: 0 });
  const gesture = useRef({
    mode: 'idle' as Mode,
    start: { x: 0, y: 0 },
    startView: identity(),
    startDist: 1,
    startMid: { x: 0, y: 0 },
    dragX: 0,
    moved: false,
    lastX: 0,
    lastT: 0,
    vx: 0,
  });

  const writeImage = (animate: boolean) => {
    const img = imgRefs.current[indexRef.current];
    if (!img) return;
    const { s, x, y } = view.current;
    img.style.transition = animate ? `transform ${ZOOM_MS}ms ease-out` : 'none';
    img.style.transform = `translate3d(${x}px, ${y}px, 0) scale(${s})`;
  };

  const writeStrip = (dx: number, animate: boolean) => {
    const strip = stripRef.current;
    const width = viewportRef.current?.clientWidth ?? 0;
    if (!strip) return;
    strip.style.transition = animate ? `transform ${SLIDE_MS}ms ease-out` : 'none';
    strip.style.transform = `translate3d(${-indexRef.current * width + dx}px, 0, 0)`;
  };

  useLayoutEffect(() => {
    writeStrip(0, false);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  /* ---------- геометрия ---------- */

  const toLocal = (clientX: number, clientY: number): Point => {
    const rect = viewportRef.current!.getBoundingClientRect();
    return { x: clientX - rect.left - rect.width / 2, y: clientY - rect.top - rect.height / 2 };
  };

  const clampPan = (x: number, y: number, s: number): Point => {
    const el = viewportRef.current;
    if (!el || s <= 1) return { x: 0, y: 0 };

    const cw = el.clientWidth;
    const ch = el.clientHeight;
    const natural = naturalSizes.current[indexRef.current];
    let dw = cw;
    let dh = ch;
    if (natural) {
      const fit = Math.min(cw / natural.w, ch / natural.h);
      dw = natural.w * fit;
      dh = natural.h * fit;
    }
    const maxX = Math.max(0, (dw * s - cw) / 2);
    const maxY = Math.max(0, (dh * s - ch) / 2);
    return { x: clamp(x, -maxX, maxX), y: clamp(y, -maxY, maxY) };
  };

  const zoomAround = (anchor: Point, from: View, nextScale: number): View => {
    const k = nextScale / from.s;
    const pan = clampPan(anchor.x - (anchor.x - from.x) * k, anchor.y - (anchor.y - from.y) * k, nextScale);
    return { s: nextScale, ...pan };
  };

  /* ---------- переключение фото ---------- */

  const goTo = (target: number) => {
    const next = clamp(target, 0, lastIndex);
    if (next !== indexRef.current) {
      const prev = imgRefs.current[indexRef.current];
      if (prev) {
        prev.style.transition = `transform ${SLIDE_MS}ms ease-out`;
        prev.style.transform = '';
      }
      view.current = identity();
      indexRef.current = next;
      setIndex(next);
      onIndexChange(next);
    }
    writeStrip(0, true);
  };

  /* ---------- тапы ---------- */

  const toggleZoom = (clientX: number, clientY: number) => {
    if (view.current.s > ZOOMED) {
      view.current = identity();
    } else {
      view.current = zoomAround(toLocal(clientX, clientY), view.current, DOUBLE_TAP_SCALE);
    }
    writeImage(true);
  };

  const handleTap = (clientX: number, clientY: number) => {
    const now = performance.now();
    const prev = lastTap.current;
    const isDouble = now - prev.t < DOUBLE_TAP_MS && Math.hypot(clientX - prev.x, clientY - prev.y) < DOUBLE_TAP_DISTANCE;

    if (isDouble) {
      lastTap.current = { t: 0, x: 0, y: 0 };
      toggleZoom(clientX, clientY);
    } else {
      lastTap.current = { t: now, x: clientX, y: clientY };
    }
  };

  /* ---------- жесты ---------- */

  const beginSingle = (p: Point) => {
    const g = gesture.current;
    g.mode = view.current.s > ZOOMED ? 'pan' : 'swipe';
    g.start = p;
    g.startView = { ...view.current };
    g.dragX = 0;
    g.moved = false;
    g.lastX = p.x;
    g.lastT = performance.now();
    g.vx = 0;
  };

   const handlePointerDown = (e: ReactPointerEvent<HTMLDivElement>) => {
    if (e.pointerType === 'mouse' && e.button !== 0) return;
    if (pointers.current.size >= 2) return;

    try {
      e.currentTarget.setPointerCapture(e.pointerId);
    } catch {
      // ignore
    }
    pointers.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
    const g = gesture.current;

    if (pointers.current.size === 1) {
      beginSingle({ x: e.clientX, y: e.clientY });
      return;
    }

    if (g.mode === 'swipe') writeStrip(0, true);
    const [a, b] = [...pointers.current.values()];
    g.mode = 'pinch';
    g.startDist = Math.hypot(a.x - b.x, a.y - b.y) || 1;
    g.startMid = toLocal((a.x + b.x) / 2, (a.y + b.y) / 2);
    g.startView = { ...view.current };
    g.moved = true;
  };

  const handlePointerMove = (e: ReactPointerEvent<HTMLDivElement>) => {
    if (!pointers.current.has(e.pointerId)) return;
    pointers.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
    const g = gesture.current;

    if (g.mode === 'pinch' && pointers.current.size >= 2) {
      const [a, b] = [...pointers.current.values()];
      const dist = Math.hypot(a.x - b.x, a.y - b.y);
      const mid = toLocal((a.x + b.x) / 2, (a.y + b.y) / 2);
      const s = clamp(g.startView.s * (dist / g.startDist), 1, MAX_SCALE);
      const k = s / g.startView.s;
      const pan = clampPan(mid.x - (g.startMid.x - g.startView.x) * k, mid.y - (g.startMid.y - g.startView.y) * k, s);
      view.current = { s, ...pan };
      writeImage(false);
      return;
    }

    if (g.mode === 'pan') {
      const dx = e.clientX - g.start.x;
      const dy = e.clientY - g.start.y;
      if (Math.hypot(dx, dy) > TAP_MOVE_PX) g.moved = true;
      view.current = { s: view.current.s, ...clampPan(g.startView.x + dx, g.startView.y + dy, view.current.s) };
      writeImage(false);
      return;
    }

    if (g.mode === 'swipe') {
      const dx = e.clientX - g.start.x;
      if (Math.abs(dx) > TAP_MOVE_PX) g.moved = true;

      const now = performance.now();
      g.vx = (e.clientX - g.lastX) / Math.max(1, now - g.lastT);
      g.lastX = e.clientX;
      g.lastT = now;

      const atEdge = (dx > 0 && indexRef.current === 0) || (dx < 0 && indexRef.current === lastIndex);
      g.dragX = atEdge ? dx * 0.3 : dx; 
      writeStrip(g.dragX, false);
    }  
  };

  const handlePointerEnd = (e: ReactPointerEvent<HTMLDivElement>) => {
    if (!pointers.current.has(e.pointerId)) return;
    pointers.current.delete(e.pointerId);
    const g = gesture.current;

    if (g.mode === 'pinch') {
      if (view.current.s < 1.02) {
        view.current = identity();
        writeImage(true);
      }
      const rest = [...pointers.current.values()];
      if (rest.length === 1 && view.current.s > ZOOMED) {
        beginSingle(rest[0]); 
        g.moved = true;
      } else {
        g.mode = 'idle';
      }
      return;
    }

    if (pointers.current.size > 0) return;

    if (g.mode === 'swipe') {
      const width = viewportRef.current?.clientWidth ?? 1;
      const vx = performance.now() - g.lastT > 100 ? 0 : g.vx; 

      if (!g.moved) {
        writeStrip(0, true);
        handleTap(e.clientX, e.clientY);
      } else if ((g.dragX < -width * 0.12 || vx < -FLING_SPEED) && indexRef.current < lastIndex) {
        goTo(indexRef.current + 1);
      } else if ((g.dragX > width * 0.12 || vx > FLING_SPEED) && indexRef.current > 0) {
        goTo(indexRef.current - 1);
      } else {
        writeStrip(0, true);
      }
    } else if (g.mode === 'pan' && !g.moved) {
      handleTap(e.clientX, e.clientY);
    }
    g.mode = 'idle';
  };

    const handleWheel = (e: ReactWheelEvent<HTMLDivElement>) => {
    const current = view.current;

    if (
      current.s <= ZOOMED &&
      Math.abs(e.deltaX) > Math.abs(e.deltaY) &&
      Math.abs(e.deltaX) > 2
    ) {
      e.preventDefault();
      const now = performance.now();
      const state = wheelRef.current;

      if (now < state.lockedUntil) return;

      state.accX += e.deltaX;
      if (Math.abs(state.accX) >= 45) {
        if (state.accX > 0 && indexRef.current < lastIndex) {
          goTo(indexRef.current + 1);
        } else if (state.accX < 0 && indexRef.current > 0) {
          goTo(indexRef.current - 1);
        }
        state.accX = 0;
        state.lockedUntil = now + 400;
      }
      return;
    }

    const s = clamp(current.s * Math.exp(-e.deltaY * 0.002), 1, MAX_SCALE);
    if (s === current.s) return;

    view.current = s < ZOOMED ? identity() : zoomAround(toLocal(e.clientX, e.clientY), current, s);
    writeImage(false);
  };


  const goToRef = useRef(goTo);
  goToRef.current = goTo;
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'ArrowRight') goToRef.current(indexRef.current + 1);
      if (e.key === 'ArrowLeft') goToRef.current(indexRef.current - 1);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);

  const registerImage = (i: number) => (el: HTMLImageElement | null) => {
    imgRefs.current[i] = el;
    if (el?.complete && el.naturalWidth) naturalSizes.current[i] = { w: el.naturalWidth, h: el.naturalHeight };
  };

  return (
    <Box
      pos="relative"
      bg="black"
      h="100dvh"
      style={{ display: 'flex', flexDirection: 'column', overscrollBehavior: 'contain' }}
    >
      <Group
        justify="space-between"
        wrap="nowrap"
        pos="absolute"
        top={0}
        left={0}
        right={0}
        px="md"
        style={{ zIndex: 10, pointerEvents: 'none', paddingTop: 'calc(16px + env(safe-area-inset-top))' }}
      >
        <Text c="white" size="sm" fw={600} style={{ textShadow: '0 1px 3px rgba(0,0,0,0.6)' }}>
          {images.length > 1 ? `${index + 1} / ${images.length}` : ''}
        </Text>
        <Box style={{ pointerEvents: 'auto' }}>
          <CircleIconButton aria-label="Закрыть просмотр" onClick={onClose}>
            <IconX size={20} />
          </CircleIconButton>
        </Box>
      </Group>

      <Box
        ref={viewportRef}
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={handlePointerEnd}
        onPointerCancel={handlePointerEnd}
        onWheel={handleWheel}
        style={{
          flex: 1,
          minHeight: 0,
          overflow: 'hidden',
          touchAction: 'none',
          userSelect: 'none',
          cursor: 'grab',
        }}
      >
        <div ref={stripRef} style={{ display: 'flex', width: '100%', height: '100%', willChange: 'transform' }}>
          {images.map((url, i) => (
            <div key={`${url}-${i}`} style={{ flex: '0 0 100%', height: '100%', overflow: 'hidden' }}>
              <img
                ref={registerImage(i)}
                src={url}
                alt={`${alt} — фото ${i + 1}`}
                draggable={false}
                decoding="async"
                onLoad={(e) => {
                  naturalSizes.current[i] = { w: e.currentTarget.naturalWidth, h: e.currentTarget.naturalHeight };
                }}
                style={{
                  display: 'block',
                  width: '100%',
                  height: '100%',
                  objectFit: 'contain',
                  transformOrigin: 'center',
                  userSelect: 'none',
                  willChange: 'transform',
                }}
              />
            </div>
          ))}
        </div>
      </Box>

      {images.length > 1 && (
        <Group
          gap="xs"
          justify="center"
          wrap="nowrap"
          px="md"
          pt="md"
          style={{
            overflowX: 'auto',
            scrollbarWidth: 'none',
            paddingBottom: 'calc(16px + env(safe-area-inset-bottom))',
          }}
        >
          {images.map((url, i) => (
            <UnstyledButton
              key={`thumb-${url}-${i}`}
              onClick={() => goTo(i)}
              aria-label={`Фото ${i + 1} из ${images.length}`}
              style={{
                flexShrink: 0,
                borderRadius: 8,
                overflow: 'hidden',
                opacity: i === index ? 1 : 0.6,
                border: i === index ? '2px solid var(--mantine-color-yellowBrand-6)' : '1px solid rgba(255, 255, 255, 0.25)',
                transition: 'opacity 150ms ease, border-color 150ms ease',
              }}
            >
              <img
                src={url}
                alt=""
                draggable={false}
                style={{ width: 56, height: 56, objectFit: 'cover', display: 'block', userSelect: 'none' }}
              />
            </UnstyledButton>
          ))}
        </Group>
      )}
    </Box>
  );
}
