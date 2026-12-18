/* Offline target compile/link smoke test for CH32V003F4P6. */
#include <ch32v00x.h>

volatile uint32_t initialized_probe_value = 0x13579BDFu;
volatile uint32_t zero_initialized_probe_value;

int main(void)
{
    for (;;) {
        initialized_probe_value ^= 0x00000001u;
        zero_initialized_probe_value++;
        __NOP();
    }
}
