package com.urbanpulse.externaldata.resolution;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DistrictCatalogService {
    @io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"externalId","name","version"})
    public record District(String externalId,String name,String version) { }
    @io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"items","version"})
    public record Page(List<District> items,@io.swagger.v3.oas.annotations.media.Schema(nullable=true) String nextPageToken,String version) { }
    private final JdbcTemplate jdbc;
    public DistrictCatalogService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Transactional(readOnly=true)
    public Page page(int size,String token) {
        if(size<1||size>100)throw new ResolutionException(422,"VALIDATION_ERROR");
        UUID version;String after="";
        if(token==null){
            var versions=jdbc.query("select active_version_id from catalog_sources where source='DISTRICTS' and active_version_id is not null",
                    (r,n)->r.getObject(1,UUID.class));
            if(versions.isEmpty())throw new ResolutionException(503,"SOURCE_UNAVAILABLE");
            version=versions.get(0);
        }else{
            try {
                if(token.length()>512)throw new IllegalArgumentException();
                String[] parts=new String(Base64.getUrlDecoder().decode(token),StandardCharsets.UTF_8).split(":",2);
                version=UUID.fromString(parts[0]);after=parts[1];
                if(after.isEmpty()||after.length()>200)throw new IllegalArgumentException();
            }catch(RuntimeException e){throw new ResolutionException(400,"INVALID_CURSOR");}
            if(!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from catalog_versions where id=? and source='DISTRICTS')",Boolean.class,version)))
                throw new ResolutionException(400,"INVALID_CURSOR");
        }
        UUID fixed=version;
        var rows=jdbc.query("select external_id,name from catalog_entries where version_id=? and external_id>? order by external_id limit ?",
                (r,n)->new District(r.getString(1),r.getString(2),fixed.toString()),version,after,size+1);
        var items=List.copyOf(rows.subList(0,Math.min(size,rows.size())));
        String next=rows.size()>size?Base64.getUrlEncoder().withoutPadding().encodeToString(
                (version+":"+items.get(items.size()-1).externalId()).getBytes(StandardCharsets.UTF_8)):null;
        return new Page(items,next,version.toString());
    }
}
