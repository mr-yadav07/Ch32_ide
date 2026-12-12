// Minimal freestanding CH32V003F4P6 target smoke test.
// CI verifies that the selected Android/NDK compiler has a working RV32EC backend.
volatile unsigned int smoke_counter;

int main(void) {
    for (;;) {
        smoke_counter++;
    }
}
