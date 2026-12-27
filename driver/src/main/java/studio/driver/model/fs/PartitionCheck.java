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
        private final UUID uuid;

        public Leftover(String name, long sizeInBytes, boolean index, UUID uuid) {
            this.uuid = uuid;
            this.name = name;
            this.sizeInBytes = sizeInBytes;
            this.index = index;
        }

        /** The pack it is, when a former list of this device says so and nothing seems to be missing. */
        public UUID getUuid() {
            return uuid;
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

    /** Why the index cannot tell what belongs to the packs of the device. */
    public enum IndexProblem {
        /** Absent, or impossible to read. */
        UNREADABLE,
        /** Not a list of packs: cut in the middle of an entry, or overwritten with zeros. */
        DAMAGED,
        /** Lists nothing, while there is content on the card. */
        EMPTY
    }

    /** A pack of the index whose folder lacks a file every pack has. */
    public static class Incomplete {

        private final UUID uuid;
        private final String folderName;

        public Incomplete(UUID uuid, String folderName) {
            this.uuid = uuid;
            this.folderName = folderName;
        }

        public UUID getUuid() {
            return uuid;
        }

        public String getFolderName() {
            return folderName;
        }
    }

    private final IndexProblem indexProblem;
    private final List<UUID> restorable;
    private final List<Leftover> leftovers;
    private final List<UUID> missingContent;
    private final List<Incomplete> incomplete;

    public PartitionCheck(List<Leftover> leftovers, List<UUID> missingContent, List<Incomplete> incomplete) {
        this(null, List.of(), leftovers, missingContent, incomplete);
    }

    /** Nothing can be compared with an index that is itself in doubt. */
    public PartitionCheck(IndexProblem indexProblem, List<UUID> restorable) {
        this(indexProblem, restorable, List.of(), List.of(), List.of());
    }

    private PartitionCheck(IndexProblem indexProblem, List<UUID> restorable, List<Leftover> leftovers, List<UUID> missingContent, List<Incomplete> incomplete) {
        this.indexProblem = indexProblem;
        this.restorable = restorable;
        this.leftovers = leftovers;
        this.missingContent = missingContent;
        this.incomplete = incomplete;
    }

    /** {@code null} when the index can be relied on. */
    public IndexProblem getIndexProblem() {
        return indexProblem;
    }

    /** With a problem of index: the packs a former list names, and which are on the card. */
    public List<UUID> getRestorable() {
        return restorable;
    }

    public List<Incomplete> getIncomplete() {
        return incomplete;
    }

    public List<Leftover> getLeftovers() {
        return leftovers;
    }

    /** Packs the index lists, and whose folder is not on the card. */
    public List<UUID> getMissingContent() {
        return missingContent;
    }
}
