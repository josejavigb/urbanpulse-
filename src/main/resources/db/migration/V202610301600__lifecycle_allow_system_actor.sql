-- El cierre automatico por plazo (P3, spec lifecycle/006, RF12) es una accion del sistema: su StatusChange no
-- tiene usuario y actor_id queda nulo, que significa "Sistema". El resto de acciones siguen guardando el usuario.

alter table status_changes alter column actor_id drop not null;
