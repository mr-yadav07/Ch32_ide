#ifndef CH32STUDIO_EMBEDDED_H
#define CH32STUDIO_EMBEDDED_H

#include <stddef.h>
#include <stdint.h>

/* Portable helpers for freestanding embedded C projects. */
#define CH32STUDIO_BIT(n) (UINT32_C(1) << (n))
#define CH32STUDIO_ARRAY_COUNT(array) (sizeof(array) / sizeof((array)[0]))
#define CH32STUDIO_SET_BITS(reg, mask) ((reg) |= (uint32_t)(mask))
#define CH32STUDIO_CLEAR_BITS(reg, mask) ((reg) &= ~(uint32_t)(mask))

static inline uint32_t ch32studio_field_get(uint32_t mask, uint32_t value)
{
    if (mask == 0U) return 0U;
    uint32_t shift = 0U;
    while (((mask >> shift) & 1U) == 0U && shift < 31U) ++shift;
    return (value & mask) >> shift;
}

static inline uint32_t ch32studio_field_prep(uint32_t mask, uint32_t value)
{
    if (mask == 0U) return 0U;
    uint32_t shift = 0U;
    while (((mask >> shift) & 1U) == 0U && shift < 31U) ++shift;
    return (value << shift) & mask;
}

#endif /* CH32STUDIO_EMBEDDED_H */
