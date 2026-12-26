/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.driver.model.fs;

import java.util.List;
import java.util.UUID;

/** What a device partition holds that its index does not account for, and the reverse. */
public class PartitionCheck {

    /** A folder of {@code .content}, or the temporary index, that belongs to no pack of the index. */
    public static class Leftover {

        private final String name;
        private final long sizeInBytes;
        private final boolean index;

        public Leftover(String name, long sizeInBytes, boolean index) {
            this.name = name;
            this.sizeInBytes = sizeInBytes;
            this.index = index;
        }

        /** The name it is designated by. A folder is directly under {@code .content}. */
        public String getName() {
            return name;
        }

        public long getSizeInBytes() {
            return sizeInBytes;
        }

        /** Whether this is the temporary index rather than a folder of content. */
        public boolean isIndex() {
            return index;
        }
    }

    private final List<Leftover> leftovers;
    private final List<UUID> missingContent;

    public PartitionCheck(List<Leftover> leftovers, List<UUID> missingContent) {
        this.leftovers = leftovers;
        this.missingContent = missingContent;
    }

    public List<Leftover> getLeftovers() {
        return leftovers;
    }

    /** Packs the index lists, and whose folder is not on the card. */
    public List<UUID> getMissingContent() {
        return missingContent;
    }
}
