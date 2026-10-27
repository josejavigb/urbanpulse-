error id: file:///C:/Users/Javi%20H/Documents/4º%20Uni/nubes/Trabajo/urbanpulse-/src/main/java/com/urbanpulse/backend/search/controller/SearchController.java:
file:///C:/Users/Javi%20H/Documents/4º%20Uni/nubes/Trabajo/urbanpulse-/src/main/java/com/urbanpulse/backend/search/controller/SearchController.java
empty definition using pc, found symbol in pc: 
empty definition using semanticdb
empty definition using fallback
non-local guesses:

offset: 716
uri: file:///C:/Users/Javi%20H/Documents/4º%20Uni/nubes/Trabajo/urbanpulse-/src/main/java/com/urbanpulse/backend/search/controller/SearchController.java
text:
```scala
package com.urbanpulse.backend.search.controller;

import com.urbanpulse.backend.search.model.DuplicateCandidate;
import com.urbanpulse.backend.search.service.DuplicateSearchService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/search")
public class SearchController {

    private final DuplicateSearchService searchService;

    public SearchController(DuplicateSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/duplicates/{incidentId}")
    public List<DuplicateCandidate> getDuplicates(@PathVariable@@ UUID incidentId) {
        return searchService.getCandidatesForIncident(incidentId);
    }

    @PatchMapping("/duplicates/{id}/status")
    public ResponseEntity<DuplicateCandidate> updateStatus(
            @PathVariable UUID id, 
            @RequestParam String status) {
        return ResponseEntity.ok(searchService.updateStatus(id, status));
    }
}
```


#### Short summary: 

empty definition using pc, found symbol in pc: 