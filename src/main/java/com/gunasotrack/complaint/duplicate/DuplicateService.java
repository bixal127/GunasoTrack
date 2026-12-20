package com.gunasotrack.complaint.duplicate;

import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.duplicate.DuplicateDtos.FollowResponse;
import com.gunasotrack.complaint.duplicate.DuplicateDtos.FollowedComplaint;
import com.gunasotrack.complaint.duplicate.DuplicateDtos.SimilarComplaint;
import com.gunasotrack.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Spotting the same problem twice, and "This is my problem too" (brief §9).
 *
 * <p>Similar: the database narrows it to open complaints of the same category and ward from the last 48 hours
 * (a handful at most); Java then keeps those whose titles share a keyword ({@link Keywords}), best match first.
 */
@Service
public class DuplicateService {

    static final Duration WINDOW = Duration.ofHours(48);
    static final int MAX_RESULTS = 5;
    static final int MAX_FOLLOWED = 50;

    private final ComplaintRepository complaints;
    private final ComplaintFollowerRepository followers;
    private final UserRepository users;
    private final PriorityBoost boost;
    private final Clock clock;

    public DuplicateService(ComplaintRepository complaints, ComplaintFollowerRepository followers,
                            UserRepository users, PriorityBoost boost, Clock clock) {
        this.complaints = complaints;
        this.followers = followers;
        this.users = users;
        this.boost = boost;
        this.clock = clock;
    }

    /** With no keywords yet (an empty title), every recent open complaint of that category and ward is shown. */
    @Transactional(readOnly = true)
    public List<SimilarComplaint> similar(Long categoryId, Long wardId, String title, Long userId) {
        if (categoryId == null || wardId == null) {
            return List.of();
        }
        Set<String> words = Keywords.of(title);
        List<Complaint> candidates = complaints.findRecentOpen(categoryId, wardId, clock.instant().minus(WINDOW));
        Map<Complaint, Integer> scores = candidates.stream().collect(Collectors.toMap(Function.identity(),
                c -> Keywords.shared(words, Keywords.of(c.getTitle()))));
        List<Complaint> matches = candidates.stream()
                .filter(c -> words.isEmpty() || scores.get(c) > 0)
                .sorted(Comparator.comparing((Complaint c) -> scores.get(c)).reversed()
                        .thenComparing(Complaint::getCreatedAt, Comparator.reverseOrder()))
                .limit(MAX_RESULTS)
                .toList();
        if (matches.isEmpty()) {
            return List.of();
        }
        Set<Long> followed = new HashSet<>(followers.findFollowedAmong(userId,
                matches.stream().map(Complaint::getId).toList()));
        return matches.stream().map(c -> new SimilarComplaint(c.getId(), c.getTicketNo(), c.getTitle(),
                c.getStatus(), c.getStatus().getLabel(), c.getCreatedAt(), users.findCitizenIdsFor(c.getId()).size(),
                c.getReporter().getId().equals(userId), followed.contains(c.getId()))).toList();
    }

    /**
     * Follows an open complaint. Following it again changes nothing and gives the same answer. The row is locked
     * so two taps at once (or two people) are handled one after the other, and the priority boost counts right.
     */
    @Transactional
    public FollowResponse follow(Long complaintId, Long userId) {
        Complaint complaint = complaints.findForUpdate(complaintId)
                .orElseThrow(() -> new NotFoundException("Complaint not found."));
        if (complaint.getReporter().getId().equals(userId)) {
            throw new ConflictException("You filed this complaint, so you already get its updates.");
        }
        if (complaint.getStatus() == ComplaintStatus.MERGED) {
            throw new ConflictException("This complaint was joined with " + complaint.getParent().getTicketNo()
                    + ". Follow that one instead.");
        }
        if (!complaint.isOpen()) {
            throw new ConflictException("This complaint is " + complaint.getStatus().getLabel().toLowerCase()
                    + ", so there is nothing more to follow. File a new complaint if the problem is back.");
        }
        boolean raised = false;
        if (!followers.existsByComplaintIdAndUserId(complaintId, userId)) {
            Instant now = clock.instant();
            followers.save(new ComplaintFollower(complaintId, userId, now));
            raised = boost.applyIfDue(complaint, now);
        }
        return new FollowResponse(complaint.getTicketNo(), users.findCitizenIdsFor(complaintId).size(), raised);
    }

    @Transactional(readOnly = true)
    public List<FollowedComplaint> following(Long userId) {
        List<Long> ids = followers.findComplaintIdsFollowedBy(userId).stream().limit(MAX_FOLLOWED).toList();
        Map<Long, Complaint> found = complaints.findAllById(ids).stream()
                .collect(Collectors.toMap(Complaint::getId, Function.identity()));
        return ids.stream().map(found::get).map(c -> new FollowedComplaint(c.getId(), c.getTicketNo(),
                c.getTitle(), c.getStatus(), c.getStatus().getLabel(), c.getCategory().getName(),
                c.getWard().getWardNo(), c.getCreatedAt())).toList();
    }
}
