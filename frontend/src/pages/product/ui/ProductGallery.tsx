import { Box, Group, Modal } from '@mantine/core';
import { useEffect, useRef, useState } from 'react';

import { ProductImage } from '../../../shared/ui/ProductImage';
import { ImageViewer } from './ImageViewer';

interface ProductGalleryProps {
  images?: string[];
  alt: string;
}

export function ProductGallery({ images = [], alt }: ProductGalleryProps) {
  const [activeIndex, setActiveIndex] = useState(0);
  const [fullscreenOpened, setFullscreenOpened] = useState(false);

  const inlineRef = useRef<HTMLDivElement>(null);
  const imagesKey = images.join('|');

  useEffect(() => {
    setActiveIndex(0);
    inlineRef.current?.scrollTo({ left: 0 });
  }, [imagesKey]);

  useEffect(() => {
    if (fullscreenOpened) return;
    const el = inlineRef.current;
    if (!el) return;

    const frame = requestAnimationFrame(() => {
      if (el.clientWidth) {
        el.scrollTo({ left: activeIndex * el.clientWidth });
      }
    });
    return () => cancelAnimationFrame(frame);
  }, [fullscreenOpened, activeIndex]);

  const handleScroll = (el: HTMLDivElement) => {
    if (!el.clientWidth) return;
    const nextIndex = Math.round(el.scrollLeft / el.clientWidth);
    if (nextIndex !== activeIndex && nextIndex >= 0 && nextIndex < images.length) {
      setActiveIndex(nextIndex);
    }
  };

  if (images.length === 0) {
    return <ProductImage alt={alt} size="full" />;
  }

  return (
    <>
      <Box pos="relative">
        <Box
          ref={inlineRef}
          onScroll={(e) => handleScroll(e.currentTarget)}
          style={{
            display: 'flex',
            overflowX: 'auto',
            scrollSnapType: 'x mandatory',
            scrollbarWidth: 'none',
            WebkitOverflowScrolling: 'touch',
          }}
        >
          {images.map((url, index) => (
            <Box
              key={`${url}-${index}`}
              onClick={() => {
                setActiveIndex(index);
                setFullscreenOpened(true);
              }}
              style={{
                flex: '0 0 100%',
                scrollSnapAlign: 'start',
                cursor: 'zoom-in',
              }}
            >
              <ProductImage src={url} alt={alt} size="full" />
            </Box>
          ))}
        </Box>

        {images.length > 1 && (
          <Group
            gap={6}
            justify="center"
            pos="absolute"
            bottom={10}
            left={0}
            right={0}
            style={{ pointerEvents: 'none' }}
          >
            {images.map((_, index) => (
              <Box
                key={index}
                w={index === activeIndex ? 16 : 6}
                h={6}
                style={{
                  borderRadius: 999,
                  backgroundColor:
                    index === activeIndex
                      ? 'var(--mantine-color-yellowBrand-6)'
                      : 'rgba(0, 0, 0, 0.28)',
                  transition: 'width 150ms ease, background-color 150ms ease',
                }}
              />
            ))}
          </Group>
        )}
      </Box>

      <Modal
        opened={fullscreenOpened}
        onClose={() => setFullscreenOpened(false)}
        fullScreen
        withCloseButton={false}
        padding={0}
      >
        {fullscreenOpened && (
          <ImageViewer
            images={images}
            alt={alt}
            initialIndex={activeIndex}
            onIndexChange={setActiveIndex}
            onClose={() => setFullscreenOpened(false)}
          />
        )}
      </Modal>
    </>
  );
}
