package studybooks.rating;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import studybooks.rating.RatingService.RatingView;

@RestController
@RequestMapping("/api/v1")
public class RatingController {

    public record RatingRequest(Integer stars, String comment) {}

    private final RatingService ratings;

    public RatingController(RatingService ratings) {
        this.ratings = ratings;
    }

    @PostMapping("/orders/{id}/rating")
    public ResponseEntity<Map<String, RatingView>> rate(@AuthenticationPrincipal Long userId,
                                                        @PathVariable long id,
                                                        @RequestBody(required = false) RatingRequest request) {
        RatingView view = ratings.rate(userId, id,
                request == null ? null : request.stars(),
                request == null ? null : request.comment());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("data", view));
    }

    @GetMapping("/me/ratings")
    public Map<String, List<RatingView>> mine(@AuthenticationPrincipal Long userId) {
        return Map.of("data", ratings.mine(userId));
    }
}
