#ifndef CH32_CORE_UTILS_H
#define CH32_CORE_UTILS_H

#include <stdint.h>

/* Small, hardware-neutral helpers for CH32 C projects. */
static inline uint32_t ch32_core_bit(uint8_t position)
{
    return (position < 32u) ? (UINT32_C(1) << position) : UINT32_C(0);
}

static inline uint32_t ch32_core_clamp_u32(uint32_t value, uint32_t low, uint32_t high)
{
    return (value < low) ? low : ((value > high) ? high : value);
}

static inline uint8_t ch32_core_bool(uint32_t value)
{
    return value ? 1u : 0u;
}

#endif /* CH32_CORE_UTILS_H */
