#include <ch32v00X.h>

/*
 * Minimal reset-clock environment for the CH32V004 bring-up backend.
 * Keep the reset HSI clock until the V2C clock tree has been validated
 * against the exact part and board. This avoids inheriting V006-specific
 * GPIO/clock assumptions from another example project.
 */
uint32_t SystemCoreClock = HSI_VALUE;

void SystemInit(void)
{
    /* Reset state already selects the internal HSI clock. */
}

void SystemCoreClockUpdate(void)
{
    SystemCoreClock = HSI_VALUE;
}
