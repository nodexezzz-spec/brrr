#ifndef GAMEPORT_RUNTIME_PORT_GAME_H
#define GAMEPORT_RUNTIME_PORT_GAME_H

#ifdef __cplusplus
extern "C" {
#endif

typedef struct PortGame PortGame;

/* Game-side contract. Implementations are supplied by each native port. */
int port_game_init(PortGame *game);
void port_game_handle_input(PortGame *game, int button, int pressed);
void port_game_update(PortGame *game, double delta_seconds);
void port_game_render(PortGame *game);
void port_game_shutdown(PortGame *game);

#ifdef __cplusplus
}
#endif

#endif
