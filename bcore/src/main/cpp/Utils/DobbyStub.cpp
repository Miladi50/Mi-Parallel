// Mi Parallel: x86_64 builds have no Dobby. Inline hooks report failure; callers fall back gracefully.
extern "C" int DobbyHook(void *address, void *replace_func, void **origin_func) {
    (void) address; (void) replace_func;
    if (origin_func) *origin_func = nullptr;
    return -1;
}
