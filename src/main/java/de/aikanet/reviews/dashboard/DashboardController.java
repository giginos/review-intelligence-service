package de.aikanet.reviews.dashboard;

import java.util.Optional;
import java.util.function.LongFunction;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import de.aikanet.reviews.comparison.ComparisonResults;
import de.aikanet.reviews.results.StoredResultReader;

@RestController
@ConditionalOnWebApplication
class DashboardController {

    private static final Pattern RESULT_ID = Pattern.compile("[1-9]\\d{0,18}");
    private final LongFunction<Optional<StoredResultReader.Result>> find;
    private final LongFunction<Optional<ComparisonResults.Result>> comparisons;

    @Autowired
    DashboardController(StoredResultReader results, ComparisonResults comparisons) {
        this(results::find, comparisons::find);
    }

    DashboardController(LongFunction<Optional<StoredResultReader.Result>> find) {
        this(find, _ -> Optional.empty());
    }

    DashboardController(LongFunction<Optional<StoredResultReader.Result>> find,
                        LongFunction<Optional<ComparisonResults.Result>> comparisons) {
        this.find = find;
        this.comparisons = comparisons;
    }

    @GetMapping("/")
    ResponseEntity<Resource> page() {
        return asset("index.html", "text/html;charset=UTF-8");
    }

    @GetMapping("/dashboard.css")
    ResponseEntity<Resource> stylesheet() {
        return asset("dashboard.css", "text/css;charset=UTF-8");
    }

    @GetMapping("/dashboard.js")
    ResponseEntity<Resource> script() {
        return asset("dashboard.js", "text/javascript;charset=UTF-8");
    }

    @GetMapping(path = "/api/results/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<StoredResultReader.Result> result(@PathVariable String id) {
        return lookup(id, find);
    }

    @GetMapping(path = "/api/comparisons/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ComparisonResults.Result> comparison(@PathVariable String id) {
        return lookup(id, comparisons);
    }

    private static <T> ResponseEntity<T> lookup(String id, LongFunction<Optional<T>> finder) {
        if (!RESULT_ID.matcher(id).matches()) {
            return ResponseEntity.badRequest().build();
        }
        try {
            return ResponseEntity.of(finder.apply(Long.parseLong(id)));
        } catch (NumberFormatException _) {
            return ResponseEntity.badRequest().build();
        }
    }

    @ExceptionHandler({DataAccessException.class, IllegalStateException.class})
    ResponseEntity<Void> unavailable() {
        return ResponseEntity.internalServerError().build();
    }

    private static ResponseEntity<Resource> asset(String name, String contentType) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(contentType))
                .body(new ClassPathResource("dashboard/" + name));
    }
}
