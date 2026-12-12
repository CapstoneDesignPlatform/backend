package com.capdi.backend.domain.client.entity;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.expert.entity.MimeTypeEnum;
import com.capdi.backend.global.entity.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "client_announcement_files", indexes = {
        @Index(name = "idx_client_announcement_files_owner", columnList = "owner_user_id,announcement_id")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ClientAnnouncementFile extends BaseTimeEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private Long ownerUserId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "announcement_id")
    private Announcement announcement;

    @Column(name = "original_name", nullable = false, length = 255)
    private String originalName;
    @Column(name = "stored_name", nullable = false, length = 100, unique = true)
    private String storedName;
    @Column(name = "file_path", nullable = false, length = 500)
    private String filePath;
    @Column(name = "file_size", nullable = false)
    private long fileSize;
    @Enumerated(EnumType.STRING)
    @Column(name = "mime_type", nullable = false, length = 30)
    private MimeTypeEnum mimeType;

    public ClientAnnouncementFile(Long ownerUserId, String originalName, String storedName,
                                  String filePath, long fileSize, MimeTypeEnum mimeType) {
        this.ownerUserId = ownerUserId;
        this.originalName = originalName;
        this.storedName = storedName;
        this.filePath = filePath;
        this.fileSize = fileSize;
        this.mimeType = mimeType;
    }

    public void attach(Announcement announcement) {
        if (this.announcement != null) throw new IllegalStateException("File is already attached");
        this.announcement = announcement;
    }
}
