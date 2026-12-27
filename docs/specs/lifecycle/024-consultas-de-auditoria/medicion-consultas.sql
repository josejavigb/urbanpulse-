-- Lo que se repite sin índices y con ellos. Lo llama medicion.sql. De cada consulta cuenta la tercera ejecución
explain (analyze, buffers) execute read_events (:'incident');
explain (analyze, buffers) execute read_events (:'incident');
explain (analyze, buffers) execute read_events (:'incident');
begin;
explain (analyze, buffers) execute delete_periods (:'incident');
rollback;
begin;
explain (analyze, buffers) execute delete_periods (:'incident');
rollback;
begin;
explain (analyze, buffers) execute delete_periods (:'incident');
rollback;
\timing on
begin;
select pg_temp.insert_events();
rollback;
begin;
select pg_temp.insert_events();
rollback;
begin;
select pg_temp.insert_events();
rollback;
begin;
select pg_temp.insert_periods();
rollback;
begin;
select pg_temp.insert_periods();
rollback;
begin;
select pg_temp.insert_periods();
rollback;
\timing off
