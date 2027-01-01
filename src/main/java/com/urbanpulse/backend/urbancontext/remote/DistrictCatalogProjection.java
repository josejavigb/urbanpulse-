package com.urbanpulse.backend.urbancontext.remote;

import com.urbanpulse.backend.urbancontext.DistrictOption;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class DistrictCatalogProjection {
    private final JdbcTemplate jdbc;
    private final JsonMapper mapper=JsonMapper.builder().build();
    public DistrictCatalogProjection(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Transactional
    public void publish(String version,List<DistrictOption> districts,Instant checkedAt) {
        jdbc.update("""
                insert into urban_district_catalog(singleton,version,items_json,checked_at) values(true,?,?,?)
                on conflict(singleton) do update set version=excluded.version,items_json=excluded.items_json,checked_at=excluded.checked_at
                where urban_district_catalog.checked_at<=excluded.checked_at
                """,version,mapper.writeValueAsString(districts),checkedAt.atOffset(ZoneOffset.UTC));
    }
    @Transactional(readOnly=true)
    public Optional<List<DistrictOption>> current() {
        var rows=jdbc.query("select items_json from urban_district_catalog where singleton=true",(r,n)->r.getString(1));
        return rows.isEmpty()?Optional.empty():Optional.of(List.of(mapper.readValue(rows.get(0),DistrictOption[].class)));
    }
}
