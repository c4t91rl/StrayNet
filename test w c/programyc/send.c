#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <errno.h>
#include <sys/socket.h>
#include <bluetooth/bluetooth.h>
#include <bluetooth/hci.h>
#include <bluetooth/hci_lib.h>

int main(int argc, char **argv) {
    const char *message = (argc > 1) ? argv[1] : "SOS: EMERGENCY";
    
    // 1. Open the default Bluetooth adapter (hci0)
    int dev_id = hci_get_route(NULL);
    int sock = hci_open_dev(dev_id);
    if (dev_id < 0 || sock < 0) {
        perror("Failed to open Bluetooth device (try running with sudo)");
        return 1;
    }

    // 2. Set LE Advertising Parameters
    le_set_advertising_parameters_cp adv_params_cp;
    memset(&adv_params_cp, 0, sizeof(adv_params_cp));
    adv_params_cp.min_interval = htobs(0x00A0); // 100ms (0xA0 * 0.625ms)
    adv_params_cp.max_interval = htobs(0x00A0); // 100ms
    adv_params_cp.advtype = 0x03;             // ADV_NONCONN_IND (Non-connectable broadcast)
    adv_params_cp.chan_map = 0x07;            // Use all 3 advertising channels (37, 38, 39)

    struct hci_request rq;
    uint8_t status;
    memset(&rq, 0, sizeof(rq));
    rq.ogf = OGF_LE_CTL;
    rq.ocf = OCF_LE_SET_ADVERTISING_PARAMETERS;
    rq.cparam = &adv_params_cp;
    rq.clen = LE_SET_ADVERTISING_PARAMETERS_CP_SIZE;
    rq.rparam = &status;
    rq.rlen = 1;

    if (hci_send_req(sock, &rq, 1000) < 0 || status != 0) {
        perror("Failed to set advertising parameters");
        close(sock);
        return 1;
    }

    // 3. Construct the 31-byte Advertising Data Payload
    le_set_advertising_data_cp adv_data_cp;
    memset(&adv_data_cp, 0, sizeof(adv_data_cp));

    // Flags: LE General Discoverable Mode, BR/EDR Not Supported
    adv_data_cp.data[0] = 0x02; // Length of this field (2 bytes)
    adv_data_cp.data[1] = 0x01; // AD Type: Flags
    adv_data_cp.data[2] = 0x06; // Flag bits

    // Custom Payload using Manufacturer Specific Data (0xFF)
    // Max remaining space = 31 - 3 (flags) - 4 (len, type, 2-byte company ID) = 24 bytes
    size_t msg_len = strlen(message);
    if (msg_len > 24) msg_len = 24;

    adv_data_cp.data[3] = msg_len + 3; // Length: Type (1) + Company ID (2) + Message
    adv_data_cp.data[4] = 0xFF;        // AD Type: Manufacturer Specific Data
    adv_data_cp.data[5] = 0xFF;        // Company ID LSB (0xFFFF = Test/Internal)
    adv_data_cp.data[6] = 0xFF;        // Company ID MSB
    memcpy(&adv_data_cp.data[7], message, msg_len);

    adv_data_cp.length = 7 + msg_len;

    memset(&rq, 0, sizeof(rq));
    rq.ogf = OGF_LE_CTL;
    rq.ocf = OCF_LE_SET_ADVERTISING_DATA;
    rq.cparam = &adv_data_cp;
    rq.clen = LE_SET_ADVERTISING_DATA_CP_SIZE;
    rq.rparam = &status;
    rq.rlen = 1;

    if (hci_send_req(sock, &rq, 1000) < 0 || status != 0) {
        perror("Failed to set advertising data");
        close(sock);
        return 1;
    }

    // 4. Enable Advertising
    le_set_advertise_enable_cp advertise_cp;
    memset(&advertise_cp, 0, sizeof(advertise_cp));
    advertise_cp.enable = 0x01;

    memset(&rq, 0, sizeof(rq));
    rq.ogf = OGF_LE_CTL;
    rq.ocf = OCF_LE_SET_ADVERTISE_ENABLE;
    rq.cparam = &advertise_cp;
    rq.clen = LE_SET_ADVERTISE_ENABLE_CP_SIZE;
    rq.rparam = &status;
    rq.rlen = 1;

    if (hci_send_req(sock, &rq, 1000) < 0 || status != 0) {
        perror("Failed to enable advertising");
        close(sock);
        return 1;
    }

    printf("Broadcasting: \"%.*s\"\nPress Ctrl+C to stop...\n", (int)msg_len, message);
    while (1) {
        sleep(1);
    }

    close(sock);
    return 0;
}