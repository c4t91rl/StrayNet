#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <signal.h>
#include <sys/socket.h>
#include <bluetooth/bluetooth.h>
#include <bluetooth/hci.h>
#include <bluetooth/hci_lib.h>

static volatile int keep_running = 1;

void handle_sigint(int sig) {
    (void)sig;
    keep_running = 0;
}

// Parse standard BLE AD structures inside the payload
void parse_advertising_data(const uint8_t *data, size_t len, const char *addr, int8_t rssi) {
    size_t i = 0;
    while (i < len) {
        uint8_t field_len = data[i];
        if (field_len == 0 || (i + field_len) >= len) break;

        uint8_t field_type = data[i + 1];
        // Check for Manufacturer Specific Data (0xFF) with Company ID 0xFFFF
        if (field_type == 0xFF && field_len >= 4) {
            if (data[i + 2] == 0xFF && data[i + 3] == 0xFF) {
                size_t text_len = field_len - 3;
                char msg[32] = {0};
                if (text_len > 31) text_len = 31;
                memcpy(msg, &data[i + 4], text_len);
                printf("[%s] (RSSI: %d dBm) Message: %s\n", addr, rssi, msg);
            }
        }
        i += field_len + 1;
    }
}

int main(void) {
    signal(SIGINT, handle_sigint);

    int dev_id = hci_get_route(NULL);
    int sock = hci_open_dev(dev_id);
    if (dev_id < 0 || sock < 0) {
        perror("Failed to open Bluetooth device (try running with sudo)");
        return 1;
    }

    // 1. Set LE Scan Parameters (Passive scan)
    le_set_scan_parameters_cp scan_params_cp;
    memset(&scan_params_cp, 0, sizeof(scan_params_cp));
    scan_params_cp.type = 0x00;             // Passive scanning (no scan requests)
    scan_params_cp.interval = htobs(0x0010);
    scan_params_cp.window = htobs(0x0010);
    scan_params_cp.own_bdaddr_type = 0x00;
    scan_params_cp.filter = 0x00;           // Accept all advertising packets

    struct hci_request rq;
    uint8_t status;
    memset(&rq, 0, sizeof(rq));
    rq.ogf = OGF_LE_CTL;
    rq.ocf = OCF_LE_SET_SCAN_PARAMETERS;
    rq.cparam = &scan_params_cp;
    rq.clen = LE_SET_SCAN_PARAMETERS_CP_SIZE;
    rq.rparam = &status;
    rq.rlen = 1;

    if (hci_send_req(sock, &rq, 1000) < 0 || status != 0) {
        perror("Failed to set scan parameters");
        close(sock);
        return 1;
    }

    // 2. Enable Scanning (filter_dup = 0x00 so we see repeated emergency broadcasts)
    le_set_scan_enable_cp scan_cp;
    memset(&scan_cp, 0, sizeof(scan_cp));
    scan_cp.enable = 0x01;
    scan_cp.filter_dup = 0x00;

    memset(&rq, 0, sizeof(rq));
    rq.ogf = OGF_LE_CTL;
    rq.ocf = OCF_LE_SET_SCAN_ENABLE;
    rq.cparam = &scan_cp;
    rq.clen = LE_SET_SCAN_ENABLE_CP_SIZE;
    rq.rparam = &status;
    rq.rlen = 1;

    if (hci_send_req(sock, &rq, 1000) < 0 || status != 0) {
        perror("Failed to enable scanning");
        close(sock);
        return 1;
    }

    // 3. Configure HCI Socket Filter to only receive LE Meta Events
    struct hci_filter nf;
    hci_filter_clear(&nf);
    hci_filter_set_ptype(HCI_EVENT_PKT, &nf);
    hci_filter_set_event(EVT_LE_META_EVENT, &nf);
    if (setsockopt(sock, SOL_HCI, HCI_FILTER, &nf, sizeof(nf)) < 0) {
        perror("Could not set socket options");
        close(sock);
        return 1;
    }

    printf("Scanning for emergency BLE broadcasts... Press Ctrl+C to stop.\n");

    uint8_t buf[HCI_MAX_EVENT_SIZE];
    while (keep_running) {
        ssize_t len = read(sock, buf, sizeof(buf));
        if (len < 0) continue;

        // Parse HCI Event header
        evt_le_meta_event *meta = (evt_le_meta_event *)(buf + (1 + HCI_EVENT_HDR_SIZE));
        if (meta->subevent != EVT_LE_ADVERTISING_REPORT) continue;

        uint8_t num_reports = meta->data[0];
        uint8_t *offset = meta->data + 1;

        for (int i = 0; i < num_reports; i++) {
            le_advertising_info *info = (le_advertising_info *)offset;
            char addr[18];
            ba2str(&info->bdaddr, addr);

            // RSSI is the single signed byte immediately following the advertising data
            int8_t rssi = (int8_t)info->data[info->length];

            parse_advertising_data(info->data, info->length, addr, rssi);

            // Advance pointer to the next report in the event
            offset += sizeof(le_advertising_info) + info->length + 1;
        }
    }

    // 4. Clean up: Disable scanning on exit
    scan_cp.enable = 0x00;
    hci_send_req(sock, &rq, 1000);
    close(sock);
    printf("\nScan stopped.\n");
    return 0;
}