/*
 * Shared SDL runtime entry point template.
 * The current GB Recompiled backend remains in app/src/main/cpp until the
 * adapter is migrated and validated against this contract.
 */
#include "port_game.h"

int gameport_runtime_contract_version(void) {
    return 1;
}
