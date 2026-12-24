import { AspectRatio, Box, Image } from '@mantine/core';
import { IconPhoto } from '@tabler/icons-react';
import { useEffect, useState } from 'react';

type SizePreset = 'thumb' | 'card' | 'full';

interface ProductImageProps {
  src?: string;
  alt?: string;
  size?: SizePreset;
}

const presetSizes: Record<SizePreset, { w: number | string; h: number | string }> = {
  thumb: { w: 48, h: 48 },
  card: { w: '100%', h: 160 },
  full: { w: '100%', h: '100%' },
};

export function ProductImage({ src, alt = 'Товар', size = 'card' }: ProductImageProps) {
  const [error, setError] = useState(false);
  const { w, h } = presetSizes[size];

  useEffect(() => {
    setError(false);
  }, [src]);

    const isAspect = size === 'card' || size === 'full';

  const content =
    !src || error ? (
      <Box
        w={w}
        h={isAspect ? '100%' : h}
        bg="gray.1"
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          borderRadius: size === 'full' ? 0 : 8,
        }}
      >
        <IconPhoto size={size === 'thumb' ? 20 : 32} color="var(--mantine-color-gray-5)" />
      </Box>
    ) : (
      <Image
        src={src}
        alt={alt}
        w={w}
        h={isAspect ? '100%' : h}
        fit={size === 'full' ? 'cover' : 'contain'}
        radius={size === 'full' ? 0 : 8}
        onError={() => setError(true)}
      />
    );

  if (isAspect) {
    return (
      <AspectRatio ratio={size === 'full' ? 4 / 5 : 1} w="100%">
        {content}
      </AspectRatio>
    );
  }

  return content;
}
