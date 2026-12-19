package studybooks.listing;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;

@Entity
@Table(name = "listing_condition_items")
public class ListingConditionItem {

    @EmbeddedId
    private Id id;

    @MapsId("listingId")
    @ManyToOne
    @JoinColumn(name = "listing_id")
    private Listing listing;

    @jakarta.persistence.Column(name = "value_code")
    private String valueCode;

    public ListingConditionItem() {}

    public ListingConditionItem(Listing listing, String itemCode, String valueCode) {
        this.listing = listing;
        this.id = new Id(listing.getId(), itemCode);
        this.valueCode = valueCode;
    }

    public String getItemCode() { return id.itemCode; }
    public Long getListingId() { return id.listingId; }
    public String getValueCode() { return valueCode; }

    @Embeddable
    public static class Id implements Serializable {
        @jakarta.persistence.Column(name = "listing_id")
        private Long listingId;
        @jakarta.persistence.Column(name = "item_code")
        private String itemCode;

        public Id() {}
        public Id(Long listingId, String itemCode) { this.listingId = listingId; this.itemCode = itemCode; }

        @Override public boolean equals(Object o) {
            return o instanceof Id other && Objects.equals(listingId, other.listingId) && Objects.equals(itemCode, other.itemCode);
        }
        @Override public int hashCode() { return Objects.hash(listingId, itemCode); }
    }
}
