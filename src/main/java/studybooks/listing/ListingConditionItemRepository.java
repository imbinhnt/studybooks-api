package studybooks.listing;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ListingConditionItemRepository extends JpaRepository<ListingConditionItem, ListingConditionItem.Id> {
    List<ListingConditionItem> findByListing(Listing listing);
    List<ListingConditionItem> findByListingIn(List<Listing> listings);
}
