#ifndef CH32STUDIO_UTILS_H
#define CH32STUDIO_UTILS_H

#include <stdint.h>

/* Small, dependency-free helpers for CH32 bare-metal projects. */
static inline uint32_t ch32studio_clamp_u32(uint32_t value,
                                             uint32_t minimum,
                                             uint32_t maximum)
{
    return value < minimum ? minimum : (value > maximum ? maximum : value);
}

static inline uint32_t ch32studio_map_u32(uint32_t value,
                                          uint32_t in_min,
                                          uint32_t in_max,
                                          uint32_t out_min,
                                          uint32_t out_max)
{
    if (in_max == in_min) return out_min;
    value = ch32studio_clamp_u32(value, in_min, in_max);
    return out_min + (uint32_t)(((uint64_t)(value - in_min) *
                                (out_max - out_min)) / (in_max - in_min));
}

static inline uint32_t ch32studio_bit_read(uint32_t value, uint8_t bit)
{
    return (value >> bit) & 1U;
}

static inline uint32_t ch32studio_bit_set(uint32_t value, uint8_t bit)
{
    return value | (1UL << bit);
}

static inline uint32_t ch32studio_bit_clear(uint32_t value, uint8_t bit)
{
    return value & ~(1UL << bit);
}

#endif /* CH32STUDIO_UTILS_H */
